package com.apidocconverter.recorder;

import burp.api.montoya.MontoyaApi;
import burp.api.montoya.http.message.HttpHeader;
import burp.api.montoya.http.message.requests.HttpRequest;
import burp.api.montoya.http.message.responses.HttpResponse;
import com.apidocconverter.analyzer.*;
import com.apidocconverter.model.*;

import java.net.URI;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Orchestrates traffic recording: receives HTTP request/response pairs,
 * runs them through analysis, and stores the resulting EndpointData.
 *
 * All heavy analysis runs on a background thread pool, never on Burp's
 * HTTP processing thread. A bounded queue prevents unbounded memory growth
 * if traffic arrives faster than we can process it.
 */
public class TrafficRecorder {

    /** Maximum request/response body size to process (512 KB). Larger bodies are skipped. */
    private static final int MAX_BODY_SIZE = 512 * 1024;

    /** Maximum items queued for processing. Beyond this, new items are silently dropped. */
    private static final int MAX_QUEUE_SIZE = 500;

    private final MontoyaApi api;
    private final StaticAssetFilter staticAssetFilter;
    private final SchemaInferrer schemaInferrer;
    private final SchemaMerger schemaMerger;
    private final PathParameterizer pathParameterizer;
    private final AuthDetector authDetector;
    private final ContentTypeAnalyzer contentTypeAnalyzer;
    private final GraphQLAnalyzer graphQLAnalyzer;

    // Active endpoint data, keyed by "host|METHOD /path/template"
    private final ConcurrentHashMap<String, EndpointData> endpoints;

    // Hosts we have seen in-scope traffic for during this recording session
    private final Set<String> activeHosts;

    // All observed base URLs
    private final Set<String> observedBaseUrls;

    // Background processing
    private final ExecutorService workerPool;
    private final AtomicInteger queueSize = new AtomicInteger(0);
    private final AtomicInteger droppedCount = new AtomicInteger(0);

    // Data version counter -- incremented on every change, used by UI to avoid redundant refreshes
    private final AtomicInteger dataVersion = new AtomicInteger(0);

    private volatile RecordingState state;
    private RecordingStateListener stateListener;
    private String lastPauseReason;

    public interface RecordingStateListener {
        void onStateChanged(RecordingState newState, String message);
    }

    public TrafficRecorder(MontoyaApi api) {
        this.api = api;
        this.staticAssetFilter = new StaticAssetFilter();
        this.schemaInferrer = new SchemaInferrer();
        this.schemaMerger = new SchemaMerger();
        this.pathParameterizer = new PathParameterizer();
        this.authDetector = new AuthDetector();
        this.contentTypeAnalyzer = new ContentTypeAnalyzer();
        this.graphQLAnalyzer = new GraphQLAnalyzer(schemaInferrer);
        this.endpoints = new ConcurrentHashMap<>();
        this.activeHosts = Collections.synchronizedSet(new LinkedHashSet<>());
        this.observedBaseUrls = Collections.synchronizedSet(new LinkedHashSet<>());
        this.state = RecordingState.STOPPED;

        // Single worker thread -- serializes analysis work, prevents contention
        this.workerPool = new ThreadPoolExecutor(
                1, 1, 60L, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(MAX_QUEUE_SIZE),
                r -> {
                    Thread t = new Thread(r, "APIDocConverter-Worker");
                    t.setDaemon(true);
                    t.setPriority(Thread.MIN_PRIORITY);
                    return t;
                },
                new ThreadPoolExecutor.DiscardPolicy() // Silently drop if queue is full
        );
    }

    public void setStateListener(RecordingStateListener listener) {
        this.stateListener = listener;
    }

    // --- State Management ---

    public RecordingState getState() {
        return state;
    }

    public boolean isRecording() {
        return state == RecordingState.RECORDING;
    }

    public void startRecording() {
        state = RecordingState.RECORDING;
        lastPauseReason = null;
        droppedCount.set(0);
        notifyStateChange("Recording started");
    }

    public void pauseRecording(String reason) {
        state = RecordingState.PAUSED;
        lastPauseReason = reason;
        notifyStateChange(reason != null ? reason : "Recording paused");
    }

    public void resumeRecording() {
        state = RecordingState.RECORDING;
        lastPauseReason = null;
        droppedCount.set(0);
        notifyStateChange("Recording resumed");
    }

    public void stopRecording() {
        state = RecordingState.STOPPED;
        lastPauseReason = null;
        notifyStateChange("Recording stopped");
    }

    public void clearData() {
        endpoints.clear();
        activeHosts.clear();
        observedBaseUrls.clear();
        dataVersion.incrementAndGet();
    }

    public String getLastPauseReason() {
        return lastPauseReason;
    }

    /**
     * Shuts down the background worker pool. Call on extension unload.
     */
    public void shutdown() {
        workerPool.shutdownNow();
    }

    private void notifyStateChange(String message) {
        if (stateListener != null) {
            stateListener.onStateChanged(state, message);
        }
    }

    // --- Scope Change Handling ---

    public void onScopeChanged() {
        if (state != RecordingState.RECORDING) {
            return;
        }

        List<String> removedHosts = new ArrayList<>();
        synchronized (activeHosts) {
            for (String host : activeHosts) {
                String probeUrl = "https://" + host + "/";
                if (!api.scope().isInScope(probeUrl)) {
                    String httpProbe = "http://" + host + "/";
                    if (!api.scope().isInScope(httpProbe)) {
                        removedHosts.add(host);
                    }
                }
            }
        }

        if (!removedHosts.isEmpty()) {
            String hostsStr = String.join(", ", removedHosts);
            pauseRecording("Recording paused: " + hostsStr + " was removed from scope");
            api.logging().logToOutput("[API Doc Converter] " + lastPauseReason);
        }
    }

    // --- Async Traffic Recording ---

    /**
     * Called from the HTTP handler (on Burp's thread). Enqueues the work
     * for background processing. Returns immediately.
     *
     * @param request      The HTTP request (metadata accessed here is safe)
     * @param response     The HTTP response (metadata accessed here is safe)
     * @param requestBody  Pre-extracted request body string
     * @param responseBody Pre-extracted response body string
     */
    public void enqueueRecord(HttpRequest request, HttpResponse response,
                               String requestBody, String responseBody) {
        // Quick pre-checks on Burp's thread (very fast, no parsing)
        String path = request.path();
        String pathOnly = path;
        int queryIdx = path.indexOf('?');
        if (queryIdx >= 0) {
            pathOnly = path.substring(0, queryIdx);
        }

        String responseContentType = getHeaderValue(response.headers(), "Content-Type");
        if (staticAssetFilter.shouldFilter(pathOnly, responseContentType)) {
            return;
        }

        // Body size guard
        if (requestBody != null && requestBody.length() > MAX_BODY_SIZE) {
            requestBody = null; // Skip body analysis, still record the endpoint
        }
        if (responseBody != null && responseBody.length() > MAX_BODY_SIZE) {
            responseBody = null;
        }

        // Capture everything we need from the Burp objects NOW
        final String url = request.url();
        final String method = request.method().toUpperCase();
        final String fullPath = path;
        final String cleanPath = pathOnly;
        final String reqContentType = getHeaderValue(request.headers(), "Content-Type");
        final String respContentType = responseContentType;
        final int statusCode = response.statusCode();
        final List<HttpHeader> reqHeaders = request.headers();
        final String finalRequestBody = requestBody;
        final String finalResponseBody = responseBody;

        // Submit to background pool
        try {
            workerPool.submit(() -> {
                processRecord(url, method, fullPath, cleanPath, reqHeaders,
                        reqContentType, respContentType, statusCode,
                        finalRequestBody, finalResponseBody);
            });
        } catch (RejectedExecutionException e) {
            droppedCount.incrementAndGet();
        }
    }

    /**
     * Runs on the background worker thread. Does all the heavy analysis.
     */
    private void processRecord(String url, String method, String fullPath, String pathOnly,
                                List<HttpHeader> reqHeaders,
                                String requestContentType, String responseContentType,
                                int statusCode, String requestBody, String responseBody) {
        try {
            String host = extractHost(url);
            if (host != null) {
                activeHosts.add(host);
            }

            String baseUrl = extractBaseUrl(url);
            if (baseUrl != null) {
                observedBaseUrls.add(baseUrl);
            }

            String pathTemplate = pathParameterizer.parameterize(pathOnly);

            String endpointKey = (host != null ? host : "") + "|" + method + " " + pathTemplate;
            EndpointData endpoint = endpoints.computeIfAbsent(endpointKey,
                    k -> new EndpointData(method, pathTemplate, host));

            endpoint.incrementHitCount();
            endpoint.addObservedPath(pathOnly);
            if (baseUrl != null) {
                endpoint.setBaseUrl(baseUrl);
            }

            // Content types
            String cleanRequestCt = contentTypeAnalyzer.extractMimeType(requestContentType);
            String cleanResponseCt = contentTypeAnalyzer.extractMimeType(responseContentType);
            endpoint.addRequestContentType(cleanRequestCt);
            endpoint.addResponseContentType(cleanResponseCt);

            // Auth detection (lightweight -- just header scanning)
            AuthInfo requestAuth = authDetector.detectFromHeaders(reqHeaders, fullPath);
            endpoint.getAuthInfo().merge(requestAuth);

            // Query parameters
            processQueryParameters(fullPath, endpoint);

            // Path parameters
            processPathParameters(pathTemplate, pathOnly, endpoint);

            // Request body (only if within size limit)
            if (requestBody != null && !requestBody.isEmpty()) {
                processRequestBody(requestBody, cleanRequestCt, endpoint);
            }

            // GraphQL detection
            if (requestBody != null && graphQLAnalyzer.isGraphQLRequest(pathOnly, requestBody, cleanRequestCt)) {
                endpoint.setGraphQL(true);
                graphQLAnalyzer.processGraphQLRequest(requestBody, responseBody, endpoint);
            }

            // Response schema (only if within size limit and JSON)
            if (responseBody != null && !responseBody.isEmpty()
                    && contentTypeAnalyzer.isJsonContentType(cleanResponseCt)) {
                SchemaNode responseSchema = schemaInferrer.infer(responseBody);
                if (responseSchema != null) {
                    SchemaNode existing = endpoint.getResponseSchemas().get(statusCode);
                    if (existing != null) {
                        endpoint.addResponseSchema(statusCode, schemaMerger.merge(existing, responseSchema));
                    } else {
                        endpoint.addResponseSchema(statusCode, responseSchema);
                    }
                }
            }

            dataVersion.incrementAndGet();

        } catch (Exception e) {
            api.logging().logToError("[API Doc Converter] Error processing record: " + e.getMessage());
        }
    }

    // --- Helper Methods ---

    private void processQueryParameters(String fullPath, EndpointData endpoint) {
        int queryIdx = fullPath.indexOf('?');
        if (queryIdx < 0) return;

        String queryString = fullPath.substring(queryIdx + 1);
        int fragIdx = queryString.indexOf('#');
        if (fragIdx >= 0) {
            queryString = queryString.substring(0, fragIdx);
        }

        String[] pairs = queryString.split("&");
        for (String pair : pairs) {
            String[] parts = pair.split("=", 2);
            String name = urlDecode(parts[0]);
            String value = parts.length > 1 ? urlDecode(parts[1]) : "";

            if (name.isEmpty()) continue;

            ParameterData existing = endpoint.getQueryParameters().get(name);
            if (existing != null) {
                existing.incrementObservationCount();
                SchemaNode valueSchema = schemaInferrer.inferFromValue(value);
                existing.setSchema(schemaMerger.merge(existing.getSchema(), valueSchema));
                if (existing.getExample() == null) {
                    existing.setExample(value);
                }
            } else {
                ParameterData param = new ParameterData(name, ParameterData.ParameterLocation.QUERY);
                param.setSchema(schemaInferrer.inferFromValue(value));
                param.setExample(value);
                param.incrementObservationCount();
                endpoint.addQueryParameter(name, param);
            }
        }
    }

    private void processPathParameters(String template, String actualPath, EndpointData endpoint) {
        String[] templateParts = template.split("/");
        String[] actualParts = actualPath.split("/");

        for (int i = 0; i < templateParts.length && i < actualParts.length; i++) {
            String tPart = templateParts[i];
            if (tPart.startsWith("{") && tPart.endsWith("}")) {
                String paramName = tPart.substring(1, tPart.length() - 1);
                String value = actualParts[i];

                ParameterData existing = endpoint.getPathParameters().get(paramName);
                if (existing != null) {
                    existing.incrementObservationCount();
                    SchemaNode valueSchema = schemaInferrer.inferFromValue(value);
                    existing.setSchema(schemaMerger.merge(existing.getSchema(), valueSchema));
                } else {
                    ParameterData param = new ParameterData(paramName, ParameterData.ParameterLocation.PATH);
                    param.setRequired(true);
                    param.setSchema(schemaInferrer.inferFromValue(value));
                    param.setExample(value);
                    param.incrementObservationCount();
                    endpoint.addPathParameter(paramName, param);
                }
            }
        }
    }

    private void processRequestBody(String body, String contentType, EndpointData endpoint) {
        SchemaNode bodySchema = null;

        if (contentTypeAnalyzer.isJsonContentType(contentType)) {
            bodySchema = schemaInferrer.infer(body);
        } else if (contentTypeAnalyzer.isFormUrlEncoded(contentType)) {
            bodySchema = schemaInferrer.inferFromFormData(body);
        } else if (contentTypeAnalyzer.isMultipartFormData(contentType)) {
            bodySchema = new SchemaNode("object");
            bodySchema.setFormat("multipart");
        }

        if (bodySchema != null) {
            SchemaNode existingBody = endpoint.getRequestBodySchema();
            if (existingBody != null) {
                endpoint.setRequestBodySchema(schemaMerger.merge(existingBody, bodySchema));
            } else {
                endpoint.setRequestBodySchema(bodySchema);
            }
        }
    }

    private String getHeaderValue(List<HttpHeader> headers, String name) {
        for (HttpHeader header : headers) {
            if (header.name().equalsIgnoreCase(name)) {
                return header.value();
            }
        }
        return null;
    }

    private String extractHost(String url) {
        try {
            URI uri = new URI(url);
            String host = uri.getHost();
            int port = uri.getPort();
            if (port > 0 && port != 80 && port != 443) {
                return host + ":" + port;
            }
            return host;
        } catch (Exception e) {
            return null;
        }
    }

    private String extractBaseUrl(String url) {
        try {
            URI uri = new URI(url);
            String scheme = uri.getScheme();
            String host = uri.getHost();
            int port = uri.getPort();
            if (scheme == null || host == null) return null;

            StringBuilder sb = new StringBuilder();
            sb.append(scheme).append("://").append(host);
            if (port > 0 && !((port == 80 && "http".equals(scheme)) || (port == 443 && "https".equals(scheme)))) {
                sb.append(":").append(port);
            }
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    private String urlDecode(String s) {
        try {
            return java.net.URLDecoder.decode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    // --- Data Access ---

    public Map<String, EndpointData> getEndpoints() {
        return Collections.unmodifiableMap(endpoints);
    }

    public List<EndpointData> getEndpointList() {
        return new ArrayList<>(endpoints.values());
    }

    public List<EndpointData> getEndpointListForHost(String host) {
        if (host == null || host.isEmpty()) {
            return getEndpointList();
        }
        List<EndpointData> filtered = new ArrayList<>();
        for (EndpointData ep : endpoints.values()) {
            if (host.equals(ep.getHost())) {
                filtered.add(ep);
            }
        }
        return filtered;
    }

    public Set<String> getBaseUrlsForHost(String host) {
        if (host == null || host.isEmpty()) {
            return getObservedBaseUrls();
        }
        Set<String> filtered = new LinkedHashSet<>();
        for (String baseUrl : observedBaseUrls) {
            if (baseUrl.contains(host)) {
                filtered.add(baseUrl);
            }
        }
        return filtered;
    }

    public int getEndpointCount() {
        return endpoints.size();
    }

    public Set<String> getActiveHosts() {
        return Collections.unmodifiableSet(activeHosts);
    }

    public List<String> getActiveHostsSorted() {
        List<String> sorted = new ArrayList<>(activeHosts);
        Collections.sort(sorted);
        return sorted;
    }

    public Set<String> getObservedBaseUrls() {
        return Collections.unmodifiableSet(observedBaseUrls);
    }

    public PathParameterizer getPathParameterizer() {
        return pathParameterizer;
    }

    public int getDataVersion() {
        return dataVersion.get();
    }

    public int getDroppedCount() {
        return droppedCount.get();
    }
}
