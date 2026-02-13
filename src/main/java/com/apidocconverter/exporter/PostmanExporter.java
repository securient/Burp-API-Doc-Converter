package com.apidocconverter.exporter;

import com.apidocconverter.model.*;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.util.*;

/**
 * Generates a Postman Collection v2.1 from captured endpoint data.
 */
public class PostmanExporter {

    private final Gson gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /**
     * Exports endpoints as a Postman Collection v2.1 JSON string.
     */
    public String export(List<EndpointData> endpoints, Set<String> baseUrls) {
        Map<String, Object> collection = new LinkedHashMap<>();

        // Info
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("name", "Captured API Collection");
        info.put("description", "API collection auto-generated from captured HTTP traffic by API Doc Converter.");
        info.put("schema", "https://schema.getpostman.com/json/collection/v2.1.0/collection.json");
        collection.put("info", info);

        // Variables (base URL)
        List<Map<String, Object>> variables = new ArrayList<>();
        String primaryBaseUrl = baseUrls.isEmpty() ? "http://localhost" : baseUrls.iterator().next();
        Map<String, Object> baseUrlVar = new LinkedHashMap<>();
        baseUrlVar.put("key", "baseUrl");
        baseUrlVar.put("value", primaryBaseUrl);
        baseUrlVar.put("type", "string");
        variables.add(baseUrlVar);
        collection.put("variable", variables);

        // Auth (collection-level, from most common auth type)
        Map<String, Object> auth = buildCollectionAuth(endpoints);
        if (auth != null) {
            collection.put("auth", auth);
        }

        // Items (grouped by tag/path prefix)
        List<Object> items = buildItems(endpoints);
        collection.put("item", items);

        return gson.toJson(collection);
    }

    /**
     * Builds Postman items grouped by path prefix (folders).
     */
    private List<Object> buildItems(List<EndpointData> endpoints) {
        // Group by first path segment (tag)
        Map<String, List<EndpointData>> groups = new LinkedHashMap<>();
        for (EndpointData ep : endpoints) {
            String group = extractGroup(ep.getPathTemplate());
            groups.computeIfAbsent(group, k -> new ArrayList<>()).add(ep);
        }

        List<Object> items = new ArrayList<>();
        for (Map.Entry<String, List<EndpointData>> groupEntry : groups.entrySet()) {
            if (groups.size() == 1 && "root".equals(groupEntry.getKey())) {
                // Only one group, no need for folders
                for (EndpointData ep : groupEntry.getValue()) {
                    items.add(buildRequest(ep));
                }
            } else {
                Map<String, Object> folder = new LinkedHashMap<>();
                folder.put("name", groupEntry.getKey());
                List<Object> folderItems = new ArrayList<>();
                for (EndpointData ep : groupEntry.getValue()) {
                    folderItems.add(buildRequest(ep));
                }
                folder.put("item", folderItems);
                items.add(folder);
            }
        }

        return items;
    }

    /**
     * Builds a single Postman request item.
     */
    private Map<String, Object> buildRequest(EndpointData ep) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("name", ep.getMethod() + " " + ep.getPathTemplate());

        Map<String, Object> request = new LinkedHashMap<>();
        request.put("method", ep.getMethod());

        // URL
        Map<String, Object> url = new LinkedHashMap<>();
        url.put("raw", "{{baseUrl}}" + ep.getPathTemplate());
        url.put("host", Collections.singletonList("{{baseUrl}}"));

        // Path segments
        String[] pathSegments = ep.getPathTemplate().split("/");
        List<String> pathList = new ArrayList<>();
        for (String seg : pathSegments) {
            if (!seg.isEmpty()) {
                pathList.add(seg.startsWith("{") ? ":" + seg.substring(1, seg.length() - 1) : seg);
            }
        }
        url.put("path", pathList);

        // Query parameters
        if (!ep.getQueryParameters().isEmpty()) {
            List<Map<String, Object>> queryParams = new ArrayList<>();
            for (Map.Entry<String, ParameterData> entry : ep.getQueryParameters().entrySet()) {
                Map<String, Object> param = new LinkedHashMap<>();
                param.put("key", entry.getKey());
                Object example = entry.getValue().getExample();
                param.put("value", example != null ? example.toString() : "");
                queryParams.add(param);
            }
            url.put("query", queryParams);
        }

        // Path variables
        if (!ep.getPathParameters().isEmpty()) {
            List<Map<String, Object>> pathVars = new ArrayList<>();
            for (Map.Entry<String, ParameterData> entry : ep.getPathParameters().entrySet()) {
                Map<String, Object> var = new LinkedHashMap<>();
                var.put("key", entry.getKey());
                Object example = entry.getValue().getExample();
                var.put("value", example != null ? example.toString() : "");
                pathVars.add(var);
            }
            url.put("variable", pathVars);
        }

        request.put("url", url);

        // Headers
        List<Map<String, Object>> headers = new ArrayList<>();
        for (String ct : ep.getRequestContentTypes()) {
            if (ct != null) {
                Map<String, Object> header = new LinkedHashMap<>();
                header.put("key", "Content-Type");
                header.put("value", ct);
                headers.add(header);
                break; // Only first content type
            }
        }
        if (!headers.isEmpty()) {
            request.put("header", headers);
        }

        // Request body
        if (ep.getRequestBodySchema() != null && ep.isStateChanging()) {
            Map<String, Object> body = new LinkedHashMap<>();
            String primaryCt = ep.getRequestContentTypes().isEmpty() ? "application/json"
                    : ep.getRequestContentTypes().iterator().next();

            if ("application/json".equals(primaryCt)) {
                body.put("mode", "raw");
                body.put("raw", buildExampleJson(ep.getRequestBodySchema()));
                Map<String, Object> options = new LinkedHashMap<>();
                Map<String, Object> raw = new LinkedHashMap<>();
                raw.put("language", "json");
                options.put("raw", raw);
                body.put("options", options);
            } else if ("application/x-www-form-urlencoded".equals(primaryCt)) {
                body.put("mode", "urlencoded");
                List<Map<String, Object>> formData = new ArrayList<>();
                if (ep.getRequestBodySchema().getProperties() != null) {
                    for (Map.Entry<String, SchemaNode> prop : ep.getRequestBodySchema().getProperties().entrySet()) {
                        Map<String, Object> field = new LinkedHashMap<>();
                        field.put("key", prop.getKey());
                        Object example = prop.getValue().getExample();
                        field.put("value", example != null ? example.toString() : "");
                        field.put("type", "text");
                        formData.add(field);
                    }
                }
                body.put("urlencoded", formData);
            } else {
                body.put("mode", "raw");
                body.put("raw", "");
            }

            request.put("body", body);
        }

        // Auth per request
        Map<String, Object> reqAuth = buildRequestAuth(ep.getAuthInfo());
        if (reqAuth != null) {
            request.put("auth", reqAuth);
        }

        item.put("request", request);

        // Response (empty array for now)
        item.put("response", Collections.emptyList());

        return item;
    }

    /**
     * Builds an example JSON string from a schema node.
     */
    private String buildExampleJson(SchemaNode schema) {
        Object example = buildExampleValue(schema);
        return gson.toJson(example);
    }

    @SuppressWarnings("unchecked")
    private Object buildExampleValue(SchemaNode schema) {
        if (schema == null) return null;

        if (schema.getExample() != null) return schema.getExample();

        switch (schema.getType() != null ? schema.getType() : "string") {
            case "object":
                Map<String, Object> obj = new LinkedHashMap<>();
                for (Map.Entry<String, SchemaNode> prop : schema.getProperties().entrySet()) {
                    obj.put(prop.getKey(), buildExampleValue(prop.getValue()));
                }
                return obj;
            case "array":
                List<Object> arr = new ArrayList<>();
                if (schema.getItems() != null) {
                    arr.add(buildExampleValue(schema.getItems()));
                }
                return arr;
            case "integer":
                return 0;
            case "number":
                return 0.0;
            case "boolean":
                return false;
            default:
                if (!schema.getEnumValues().isEmpty()) {
                    return schema.getEnumValues().iterator().next();
                }
                return "";
        }
    }

    private Map<String, Object> buildCollectionAuth(List<EndpointData> endpoints) {
        // Find most common auth type
        Map<AuthInfo.AuthType, Integer> counts = new LinkedHashMap<>();
        for (EndpointData ep : endpoints) {
            for (AuthInfo.AuthType type : ep.getAuthInfo().getDetectedTypes()) {
                if (type != AuthInfo.AuthType.NONE) {
                    counts.merge(type, 1, Integer::sum);
                }
            }
        }

        if (counts.isEmpty()) return null;

        AuthInfo.AuthType mostCommon = Collections.max(counts.entrySet(),
                Map.Entry.comparingByValue()).getKey();

        return buildAuthObject(mostCommon);
    }

    private Map<String, Object> buildRequestAuth(AuthInfo authInfo) {
        for (AuthInfo.AuthType type : authInfo.getDetectedTypes()) {
            if (type != AuthInfo.AuthType.NONE) {
                return buildAuthObject(type);
            }
        }
        return null;
    }

    private Map<String, Object> buildAuthObject(AuthInfo.AuthType type) {
        Map<String, Object> auth = new LinkedHashMap<>();

        switch (type) {
            case BEARER_TOKEN:
                auth.put("type", "bearer");
                List<Map<String, Object>> bearerItems = new ArrayList<>();
                Map<String, Object> tokenItem = new LinkedHashMap<>();
                tokenItem.put("key", "token");
                tokenItem.put("value", "{{bearerToken}}");
                tokenItem.put("type", "string");
                bearerItems.add(tokenItem);
                auth.put("bearer", bearerItems);
                break;

            case BASIC_AUTH:
                auth.put("type", "basic");
                List<Map<String, Object>> basicItems = new ArrayList<>();
                Map<String, Object> username = new LinkedHashMap<>();
                username.put("key", "username");
                username.put("value", "{{username}}");
                username.put("type", "string");
                basicItems.add(username);
                Map<String, Object> password = new LinkedHashMap<>();
                password.put("key", "password");
                password.put("value", "{{password}}");
                password.put("type", "string");
                basicItems.add(password);
                auth.put("basic", basicItems);
                break;

            case API_KEY_HEADER:
                auth.put("type", "apikey");
                List<Map<String, Object>> apiKeyItems = new ArrayList<>();
                Map<String, Object> keyItem = new LinkedHashMap<>();
                keyItem.put("key", "key");
                keyItem.put("value", "X-API-Key");
                keyItem.put("type", "string");
                apiKeyItems.add(keyItem);
                Map<String, Object> valItem = new LinkedHashMap<>();
                valItem.put("key", "value");
                valItem.put("value", "{{apiKey}}");
                valItem.put("type", "string");
                apiKeyItems.add(valItem);
                auth.put("apikey", apiKeyItems);
                break;

            default:
                return null;
        }

        return auth;
    }

    private String extractGroup(String pathTemplate) {
        if (pathTemplate == null) return "root";
        String[] segments = pathTemplate.split("/");
        for (String segment : segments) {
            if (segment.isEmpty() || segment.equals("api") || segment.equals("v1")
                    || segment.equals("v2") || segment.equals("v3") || segment.equals("rest")) {
                continue;
            }
            if (segment.startsWith("{")) continue;
            return segment.substring(0, 1).toUpperCase() + segment.substring(1);
        }
        return "root";
    }
}
