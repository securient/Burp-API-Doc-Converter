package com.apidocconverter.model;

import java.util.*;

/**
 * Core data model representing a discovered API endpoint.
 * Aggregates observations across multiple HTTP requests to the same method + path template.
 */
public class EndpointData {

    private final String method;
    private String pathTemplate;
    private String host; // hostname (+ port if non-standard)
    private final Set<String> observedPaths;
    private final Set<String> requestContentTypes;
    private final Set<String> responseContentTypes;
    private final Map<String, ParameterData> queryParameters;
    private final Map<String, ParameterData> headerParameters;
    private final Map<String, ParameterData> pathParameters;
    private SchemaNode requestBodySchema;
    private final Map<Integer, SchemaNode> responseSchemas; // status code -> schema
    private AuthInfo authInfo;
    private final List<GraphQLOperationData> graphqlOperations;
    private int hitCount;
    private boolean isGraphQL;
    private String baseUrl; // scheme + host + port

    public EndpointData(String method, String pathTemplate, String host) {
        this.method = method.toUpperCase();
        this.pathTemplate = pathTemplate;
        this.host = host;
        this.observedPaths = new LinkedHashSet<>();
        this.requestContentTypes = new LinkedHashSet<>();
        this.responseContentTypes = new LinkedHashSet<>();
        this.queryParameters = new LinkedHashMap<>();
        this.headerParameters = new LinkedHashMap<>();
        this.pathParameters = new LinkedHashMap<>();
        this.responseSchemas = new LinkedHashMap<>();
        this.authInfo = new AuthInfo();
        this.graphqlOperations = new ArrayList<>();
        this.hitCount = 0;
        this.isGraphQL = false;
    }

    /**
     * Unique key for this endpoint: host|METHOD /pathTemplate.
     */
    public String getKey() {
        return (host != null ? host : "") + "|" + method + " " + pathTemplate;
    }

    // --- Getters and Setters ---

    public String getMethod() {
        return method;
    }

    public String getPathTemplate() {
        return pathTemplate;
    }

    public void setPathTemplate(String pathTemplate) {
        this.pathTemplate = pathTemplate;
    }

    public String getHost() {
        return host;
    }

    public void setHost(String host) {
        this.host = host;
    }

    public Set<String> getObservedPaths() {
        return observedPaths;
    }

    public void addObservedPath(String path) {
        observedPaths.add(path);
    }

    public Set<String> getRequestContentTypes() {
        return requestContentTypes;
    }

    public void addRequestContentType(String contentType) {
        if (contentType != null && !contentType.isEmpty()) {
            requestContentTypes.add(contentType);
        }
    }

    public Set<String> getResponseContentTypes() {
        return responseContentTypes;
    }

    public void addResponseContentType(String contentType) {
        if (contentType != null && !contentType.isEmpty()) {
            responseContentTypes.add(contentType);
        }
    }

    public Map<String, ParameterData> getQueryParameters() {
        return queryParameters;
    }

    public void addQueryParameter(String name, ParameterData param) {
        queryParameters.put(name, param);
    }

    public Map<String, ParameterData> getHeaderParameters() {
        return headerParameters;
    }

    public void addHeaderParameter(String name, ParameterData param) {
        headerParameters.put(name, param);
    }

    public Map<String, ParameterData> getPathParameters() {
        return pathParameters;
    }

    public void addPathParameter(String name, ParameterData param) {
        pathParameters.put(name, param);
    }

    public SchemaNode getRequestBodySchema() {
        return requestBodySchema;
    }

    public void setRequestBodySchema(SchemaNode requestBodySchema) {
        this.requestBodySchema = requestBodySchema;
    }

    public Map<Integer, SchemaNode> getResponseSchemas() {
        return responseSchemas;
    }

    public void addResponseSchema(int statusCode, SchemaNode schema) {
        responseSchemas.put(statusCode, schema);
    }

    public AuthInfo getAuthInfo() {
        return authInfo;
    }

    public void setAuthInfo(AuthInfo authInfo) {
        this.authInfo = authInfo;
    }

    public List<GraphQLOperationData> getGraphqlOperations() {
        return graphqlOperations;
    }

    public void addGraphqlOperation(GraphQLOperationData operation) {
        // Merge if same operation key already exists
        for (GraphQLOperationData existing : graphqlOperations) {
            if (existing.getKey().equals(operation.getKey())) {
                existing.incrementHitCount();
                return;
            }
        }
        graphqlOperations.add(operation);
    }

    public int getHitCount() {
        return hitCount;
    }

    public void incrementHitCount() {
        this.hitCount++;
    }

    public boolean isGraphQL() {
        return isGraphQL;
    }

    public void setGraphQL(boolean graphQL) {
        isGraphQL = graphQL;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    /**
     * Returns true if this is a state-changing method (POST, PUT, PATCH, DELETE).
     */
    public boolean isStateChanging() {
        return "POST".equals(method) || "PUT".equals(method)
                || "PATCH".equals(method) || "DELETE".equals(method);
    }
}
