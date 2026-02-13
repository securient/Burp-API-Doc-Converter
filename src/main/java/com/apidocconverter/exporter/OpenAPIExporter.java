package com.apidocconverter.exporter;

import com.apidocconverter.model.*;
import com.apidocconverter.model.AuthInfo.AuthType;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Generates an OpenAPI 3.0.3 specification from captured endpoint data.
 * Builds the spec as a nested Map tree and serializes to JSON or YAML.
 */
public class OpenAPIExporter {

    private final Gson gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private final YamlWriter yamlWriter = new YamlWriter();

    private final OpenAPIValidator validator = new OpenAPIValidator();
    private OpenAPIValidator.ValidationResult lastValidationResult;

    /**
     * Exports endpoints as an OpenAPI 3.0.3 JSON string.
     * Automatically validates and auto-fixes the spec before serialization.
     */
    public String exportJson(List<EndpointData> endpoints, Set<String> baseUrls) {
        Map<String, Object> spec = buildSpec(endpoints, baseUrls);
        lastValidationResult = validator.validate(spec);
        return gson.toJson(spec);
    }

    /**
     * Exports endpoints as an OpenAPI 3.0.3 YAML string.
     * Automatically validates and auto-fixes the spec before serialization.
     * Also validates the YAML output for structural issues.
     */
    public String exportYaml(List<EndpointData> endpoints, Set<String> baseUrls) {
        Map<String, Object> spec = buildSpec(endpoints, baseUrls);
        lastValidationResult = validator.validate(spec);

        // Generate YAML from the validated (and auto-fixed) spec
        String yaml = yamlWriter.toYaml(spec);

        // Cross-validate: export as JSON too and compare key counts as a sanity check
        // This catches YAML serialization bugs where data gets lost or mangled
        String json = gson.toJson(spec);
        int jsonKeyCount = countOccurrences(json, "\"type\"");
        int yamlTypeCount = countOccurrences(yaml, "type:");
        if (jsonKeyCount > 0 && yamlTypeCount == 0) {
            // YAML is clearly broken -- fall back to JSON with a .yaml extension hint
            lastValidationResult = new OpenAPIValidator.ValidationResult(
                    Collections.singletonList("YAML serialization failed sanity check. Output may have issues."),
                    lastValidationResult != null ? lastValidationResult.getFixCount() : 0
            );
        }

        return yaml;
    }

    private int countOccurrences(String text, String pattern) {
        int count = 0;
        int idx = 0;
        while ((idx = text.indexOf(pattern, idx)) >= 0) {
            count++;
            idx += pattern.length();
        }
        return count;
    }

    /**
     * Returns the validation result from the last export, or null if no export has been done.
     */
    public OpenAPIValidator.ValidationResult getLastValidationResult() {
        return lastValidationResult;
    }

    /**
     * Builds the complete OpenAPI spec as a Map tree.
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> buildSpec(List<EndpointData> endpoints, Set<String> baseUrls) {
        Map<String, Object> spec = new LinkedHashMap<>();

        // OpenAPI version
        spec.put("openapi", "3.0.3");

        // Info
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("title", "Captured API Specification");
        info.put("description", "API specification auto-generated from captured HTTP traffic by API Doc Converter.\n"
                + "Generated: " + LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
        info.put("version", "1.0.0");
        spec.put("info", info);

        // Servers
        if (!baseUrls.isEmpty()) {
            List<Map<String, Object>> servers = new ArrayList<>();
            for (String url : baseUrls) {
                Map<String, Object> server = new LinkedHashMap<>();
                server.put("url", url);
                servers.add(server);
            }
            spec.put("servers", servers);
        }

        // Paths
        Map<String, Object> paths = new LinkedHashMap<>();
        // Collect security schemes across all endpoints
        Set<AuthType> allAuthTypes = new LinkedHashSet<>();

        // Group endpoints by path template
        Map<String, List<EndpointData>> byPath = new LinkedHashMap<>();
        for (EndpointData ep : endpoints) {
            byPath.computeIfAbsent(ep.getPathTemplate(), k -> new ArrayList<>()).add(ep);
            allAuthTypes.addAll(ep.getAuthInfo().getDetectedTypes());
        }

        for (Map.Entry<String, List<EndpointData>> pathEntry : byPath.entrySet()) {
            Map<String, Object> pathItem = new LinkedHashMap<>();
            for (EndpointData ep : pathEntry.getValue()) {
                Map<String, Object> operation = buildOperation(ep);
                pathItem.put(ep.getMethod().toLowerCase(), operation);
            }
            paths.put(pathEntry.getKey(), pathItem);
        }
        spec.put("paths", paths);

        // Components
        Map<String, Object> components = new LinkedHashMap<>();

        // Security schemes
        Map<String, Object> securitySchemes = buildSecuritySchemes(allAuthTypes, endpoints);
        if (!securitySchemes.isEmpty()) {
            components.put("securitySchemes", securitySchemes);
        }

        if (!components.isEmpty()) {
            spec.put("components", components);
        }

        // Tags (group by path prefix)
        List<Map<String, Object>> tags = buildTags(endpoints);
        if (!tags.isEmpty()) {
            spec.put("tags", tags);
        }

        return spec;
    }

    /**
     * Builds an OpenAPI operation object for a single endpoint.
     */
    private Map<String, Object> buildOperation(EndpointData ep) {
        Map<String, Object> operation = new LinkedHashMap<>();

        // Summary
        String summary = "Auto-captured " + ep.getMethod() + " " + ep.getPathTemplate();
        if (ep.isGraphQL()) {
            summary += " (GraphQL)";
        }
        operation.put("summary", summary);

        // Tags
        String tag = extractTag(ep.getPathTemplate());
        if (tag != null) {
            operation.put("tags", Collections.singletonList(tag));
        }

        // Description for GraphQL endpoints
        if (ep.isGraphQL() && !ep.getGraphqlOperations().isEmpty()) {
            StringBuilder desc = new StringBuilder("GraphQL endpoint with observed operations:\n\n");
            for (GraphQLOperationData gqlOp : ep.getGraphqlOperations()) {
                desc.append("- **").append(gqlOp.getOperationType().getDisplayName()).append("**");
                if (gqlOp.getOperationName() != null) {
                    desc.append(": `").append(gqlOp.getOperationName()).append("`");
                }
                desc.append(" (").append(gqlOp.getHitCount()).append(" hits)\n");
            }
            operation.put("description", desc.toString());
        }

        // Parameters (path, query, header)
        List<Map<String, Object>> parameters = new ArrayList<>();
        addParameters(parameters, ep.getPathParameters());
        addParameters(parameters, ep.getQueryParameters());
        // Don't add standard headers, just custom ones tracked as parameters
        if (!parameters.isEmpty()) {
            operation.put("parameters", parameters);
        }

        // Request body
        if (ep.getRequestBodySchema() != null && ep.isStateChanging()) {
            Map<String, Object> requestBody = buildRequestBody(ep);
            operation.put("requestBody", requestBody);
        }

        // Responses
        Map<String, Object> responses = buildResponses(ep);
        operation.put("responses", responses);

        // Security
        List<Map<String, List<String>>> security = buildEndpointSecurity(ep.getAuthInfo());
        if (!security.isEmpty()) {
            operation.put("security", security);
        }

        return operation;
    }

    private void addParameters(List<Map<String, Object>> params, Map<String, ParameterData> paramMap) {
        for (Map.Entry<String, ParameterData> entry : paramMap.entrySet()) {
            ParameterData p = entry.getValue();
            Map<String, Object> param = new LinkedHashMap<>();
            param.put("name", p.getName());
            param.put("in", p.getLocation().getOpenApiName());
            param.put("required", p.isRequired() || p.getLocation() == ParameterData.ParameterLocation.PATH);

            // Schema
            if (p.getSchema() != null) {
                param.put("schema", p.getSchema().toMap());
            }

            // Example
            if (p.getExample() != null) {
                param.put("example", sanitizeExample(p.getExample()));
            }

            params.add(param);
        }
    }

    private Map<String, Object> buildRequestBody(EndpointData ep) {
        Map<String, Object> requestBody = new LinkedHashMap<>();
        requestBody.put("required", true);

        Map<String, Object> content = new LinkedHashMap<>();
        SchemaNode bodySchema = ep.getRequestBodySchema();

        for (String contentType : ep.getRequestContentTypes()) {
            if (contentType == null) continue;
            Map<String, Object> mediaType = new LinkedHashMap<>();
            if (bodySchema != null) {
                mediaType.put("schema", bodySchema.toMap());
            }
            content.put(contentType, mediaType);
        }

        // If no content types were recorded, default to application/json
        if (content.isEmpty() && bodySchema != null) {
            Map<String, Object> mediaType = new LinkedHashMap<>();
            mediaType.put("schema", bodySchema.toMap());
            content.put("application/json", mediaType);
        }

        requestBody.put("content", content);
        return requestBody;
    }

    private Map<String, Object> buildResponses(EndpointData ep) {
        Map<String, Object> responses = new LinkedHashMap<>();

        if (ep.getResponseSchemas().isEmpty()) {
            // No response schemas captured; add a default
            Map<String, Object> defaultResp = new LinkedHashMap<>();
            defaultResp.put("description", "Observed response (no schema captured)");
            responses.put("200", defaultResp);
        } else {
            for (Map.Entry<Integer, SchemaNode> entry : ep.getResponseSchemas().entrySet()) {
                Map<String, Object> responseObj = new LinkedHashMap<>();
                responseObj.put("description", "HTTP " + entry.getKey() + " response");

                Map<String, Object> content = new LinkedHashMap<>();
                for (String contentType : ep.getResponseContentTypes()) {
                    if (contentType == null) continue;
                    Map<String, Object> mediaType = new LinkedHashMap<>();
                    mediaType.put("schema", entry.getValue().toMap());
                    content.put(contentType, mediaType);
                }
                if (content.isEmpty()) {
                    Map<String, Object> mediaType = new LinkedHashMap<>();
                    mediaType.put("schema", entry.getValue().toMap());
                    content.put("application/json", mediaType);
                }

                responseObj.put("content", content);
                responses.put(String.valueOf(entry.getKey()), responseObj);
            }
        }

        return responses;
    }

    private Map<String, Object> buildSecuritySchemes(Set<AuthType> authTypes, List<EndpointData> endpoints) {
        Map<String, Object> schemes = new LinkedHashMap<>();

        for (AuthType type : authTypes) {
            switch (type) {
                case BEARER_TOKEN:
                    Map<String, Object> bearer = new LinkedHashMap<>();
                    bearer.put("type", "http");
                    bearer.put("scheme", "bearer");
                    schemes.put("bearerAuth", bearer);
                    break;

                case BASIC_AUTH:
                    Map<String, Object> basic = new LinkedHashMap<>();
                    basic.put("type", "http");
                    basic.put("scheme", "basic");
                    schemes.put("basicAuth", basic);
                    break;

                case COOKIE_SESSION:
                    Map<String, Object> cookie = new LinkedHashMap<>();
                    cookie.put("type", "apiKey");
                    cookie.put("in", "cookie");
                    cookie.put("name", "session");
                    schemes.put("cookieAuth", cookie);
                    break;

                case API_KEY_HEADER:
                    String headerName = findApiKeyHeaderName(endpoints);
                    Map<String, Object> apiKeyHeader = new LinkedHashMap<>();
                    apiKeyHeader.put("type", "apiKey");
                    apiKeyHeader.put("in", "header");
                    apiKeyHeader.put("name", headerName != null ? headerName : "X-API-Key");
                    schemes.put("apiKeyAuth", apiKeyHeader);
                    break;

                case API_KEY_QUERY:
                    String queryName = findApiKeyQueryName(endpoints);
                    Map<String, Object> apiKeyQuery = new LinkedHashMap<>();
                    apiKeyQuery.put("type", "apiKey");
                    apiKeyQuery.put("in", "query");
                    apiKeyQuery.put("name", queryName != null ? queryName : "api_key");
                    schemes.put("apiKeyQueryAuth", apiKeyQuery);
                    break;

                case CSRF_TOKEN:
                    // CSRF is typically not a standalone security scheme in OpenAPI,
                    // but we document it as a header requirement
                    Map<String, Object> csrf = new LinkedHashMap<>();
                    csrf.put("type", "apiKey");
                    csrf.put("in", "header");
                    csrf.put("name", "X-CSRF-Token");
                    csrf.put("description", "CSRF protection token");
                    schemes.put("csrfToken", csrf);
                    break;

                default:
                    break;
            }
        }

        return schemes;
    }

    private List<Map<String, List<String>>> buildEndpointSecurity(AuthInfo authInfo) {
        List<Map<String, List<String>>> security = new ArrayList<>();

        for (AuthType type : authInfo.getDetectedTypes()) {
            String schemeName = null;
            switch (type) {
                case BEARER_TOKEN: schemeName = "bearerAuth"; break;
                case BASIC_AUTH: schemeName = "basicAuth"; break;
                case COOKIE_SESSION: schemeName = "cookieAuth"; break;
                case API_KEY_HEADER: schemeName = "apiKeyAuth"; break;
                case API_KEY_QUERY: schemeName = "apiKeyQueryAuth"; break;
                case CSRF_TOKEN: schemeName = "csrfToken"; break;
                default: break;
            }
            if (schemeName != null) {
                Map<String, List<String>> securityReq = new LinkedHashMap<>();
                securityReq.put(schemeName, Collections.emptyList());
                security.add(securityReq);
            }
        }

        return security;
    }

    private List<Map<String, Object>> buildTags(List<EndpointData> endpoints) {
        Set<String> tagNames = new LinkedHashSet<>();
        for (EndpointData ep : endpoints) {
            String tag = extractTag(ep.getPathTemplate());
            if (tag != null) {
                tagNames.add(tag);
            }
        }

        List<Map<String, Object>> tags = new ArrayList<>();
        for (String tagName : tagNames) {
            Map<String, Object> tag = new LinkedHashMap<>();
            tag.put("name", tagName);
            tags.add(tag);
        }
        return tags;
    }

    /**
     * Extracts a tag name from a path template.
     * Uses the first meaningful path segment after common prefixes like /api/v1/.
     */
    private String extractTag(String pathTemplate) {
        if (pathTemplate == null) return null;
        String[] segments = pathTemplate.split("/");

        for (String segment : segments) {
            if (segment.isEmpty()) continue;
            // Skip common prefixes
            if (segment.equals("api") || segment.equals("v1") || segment.equals("v2")
                    || segment.equals("v3") || segment.equals("rest")) {
                continue;
            }
            // Skip parameters
            if (segment.startsWith("{")) continue;

            // Capitalize first letter
            return segment.substring(0, 1).toUpperCase() + segment.substring(1);
        }
        return null;
    }

    private String findApiKeyHeaderName(List<EndpointData> endpoints) {
        for (EndpointData ep : endpoints) {
            String name = ep.getAuthInfo().getApiKeyHeaderName();
            if (name != null) return name;
        }
        return null;
    }

    private String findApiKeyQueryName(List<EndpointData> endpoints) {
        for (EndpointData ep : endpoints) {
            String name = ep.getAuthInfo().getApiKeyQueryParamName();
            if (name != null) return name;
        }
        return null;
    }

    /**
     * Sanitizes example values by redacting potential secrets.
     */
    private Object sanitizeExample(Object example) {
        if (example instanceof String) {
            String s = (String) example;
            // Redact values that look like tokens/keys
            if (s.length() > 40 && s.matches("[A-Za-z0-9+/=._\\-]+")) {
                return "<REDACTED>";
            }
        }
        return example;
    }
}
