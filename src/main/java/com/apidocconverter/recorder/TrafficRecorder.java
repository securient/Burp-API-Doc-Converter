package com.apidocconverter.recorder;

import burp.api.montoya.MontoyaApi;
import burp.api.montoya.http.message.HttpHeader;
import burp.api.montoya.http.message.requests.HttpRequest;
import burp.api.montoya.http.message.responses.HttpResponse;
import com.apidocconverter.analyzer.*;
import com.apidocconverter.model.*;

import java.net.URI;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Orchestrates traffic recording: receives HTTP request/response pairs,
 * runs them through analysis, and stores the resulting EndpointData.
 */
public class TrafficRecorder {

    private final MontoyaApi api;
    private final StaticAssetFilter staticAssetFilter;
    private final SchemaInferrer schemaInferrer;
    private final SchemaMerger schemaMerger;
    private final PathParameterizer pathParameterizer;
    private final AuthDetector authDetector;
    private final ContentTypeAnalyzer contentTypeAnalyzer;
    private final GraphQLAnalyzer graphQLAnalyzer;

    // Active endpoint data, keyed by "METHOD /path/template"
    private final ConcurrentHashMap<String, EndpointData> endpoints;

    // Hosts we have seen in-scope traffic for during this recording session
    private final Set<String> activeHosts;

    // All observed base URLs
    private final Set<String> observedBaseUrls;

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
    }

    public String getLastPauseReason() {
        return lastPauseReason;
    }

    private void notifyStateChange(String message) {
        if (stateListener != null) {
            stateListener.onStateChanged(state, message);
        }
    }

    // --- Scope Change Handling ---

    /**
     * Called by ScopeChangeMonitor when scope changes.
     * Re-checks all tracked hosts and pauses if any are now out of scope.
     */
    public void onScopeChanged() {
        if (state != RecordingState.RECORDING) {
            return;
        }

        List<String> removedHosts = new ArrayList<>();
        synchronized (activeHosts) {
            Iterator<String> it = activeHosts.iterator();
            while (it.hasNext()) {
                String host = it.next();
                // Build a probe URL to check scope
                String probeUrl = "https://" + host + "/";
                if (!api.scope().isInScope(probeUrl)) {
                    // Also check http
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

    // --- Traffic Recording ---

    /**
     * Main entry point: processes an HTTP request/response pair.
     */
    public void record(HttpRequest request, HttpResponse response) {
        try {
            String url = request.url();
            String path = request.path();
            String method = request.method().toUpperCase();

            // Strip query string from path for matching
            String pathOnly = path;
            int queryIdx = path.indexOf('?');
            if (queryIdx >= 0) {
                pathOnly = path.substring(0, queryIdx);
            }

            // Get response content type for filtering
            String responseContentType = getHeaderValue(response.headers(), "Content-Type");

            // Filter static assets
            if (staticAssetFilter.shouldFilter(pathOnly, responseContentType)) {
                return;
            }

            // Track the host
            String host = extractHost(url);
            if (host != null) {
                activeHosts.add(host);
            }

            // Extract base URL
            String baseUrl = extractBaseUrl(url);
            if (baseUrl != null) {
                observedBaseUrls.add(baseUrl);
            }

            // Parameterize the path
            String pathTemplate = pathParameterizer.parameterize(pathOnly);

            // Get or create endpoint data (keyed by host|METHOD /path)
            String endpointKey = (host != null ? host : "") + "|" + method + " " + pathTemplate;
            EndpointData endpoint = endpoints.computeIfAbsent(endpointKey,
                    k -> new EndpointData(method, pathTemplate, host));

            endpoint.incrementHitCount();
            endpoint.addObservedPath(pathOnly);
            if (baseUrl != null) {
                endpoint.setBaseUrl(baseUrl);
            }

            // Content types
            String requestContentType = getHeaderValue(request.headers(), "Content-Type");
            String cleanRequestCt = contentTypeAnalyzer.extractMimeType(requestContentType);
            String cleanResponseCt = contentTypeAnalyzer.extractMimeType(responseContentType);
            endpoint.addRequestContentType(cleanRequestCt);
            endpoint.addResponseContentType(cleanResponseCt);

            // Auth detection
            AuthInfo requestAuth = authDetector.detect(request);
            endpoint.getAuthInfo().merge(requestAuth);

            // Query parameters
            processQueryParameters(path, endpoint);

            // Path parameters (from the template)
            processPathParameters(pathTemplate, pathOnly, endpoint);

            // Request body (for state-changing operations or any request with a body)
            String requestBody = request.bodyToString();
            if (requestBody != null && !requestBody.isEmpty()) {
                processRequestBody(requestBody, cleanRequestCt, endpoint);
            }

            // Check for GraphQL
            if (graphQLAnalyzer.isGraphQLRequest(pathOnly, requestBody, cleanRequestCt)) {
                endpoint.setGraphQL(true);
                graphQLAnalyzer.processGraphQLRequest(requestBody, response.bodyToString(), endpoint);
            }

            // Response schema
            int statusCode = response.statusCode();
            String responseBody = response.bodyToString();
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

            // Re-parameterize: check if we should collapse more paths
            pathParameterizer.maybeCollapse(endpoint, endpoints);

        } catch (Exception e) {
            api.logging().logToError("[API Doc Converter] Error recording traffic: " + e.getMessage());
        }
    }

    // --- Helper Methods ---

    private void processQueryParameters(String fullPath, EndpointData endpoint) {
        int queryIdx = fullPath.indexOf('?');
        if (queryIdx < 0) return;

        String queryString = fullPath.substring(queryIdx + 1);
        // Strip fragment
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

            // Skip common auth query params (handled by AuthDetector)
            ParameterData existing = endpoint.getQueryParameters().get(name);
            if (existing != null) {
                existing.incrementObservationCount();
                // Update schema with this new value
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
            // For multipart, we create a basic schema noting it's multipart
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

    /**
     * Returns endpoints filtered by host. If host is null or empty, returns all.
     */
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

    /**
     * Returns base URLs filtered by host. If host is null or empty, returns all.
     */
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

    /**
     * Returns a sorted list of active hosts for UI dropdowns.
     */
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
}
