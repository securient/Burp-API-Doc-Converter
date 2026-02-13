package com.apidocconverter.analyzer;

import com.apidocconverter.model.EndpointData;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Detects and collapses URL path segments into parameterized templates.
 * 
 * Heuristics:
 * - Purely numeric segments (e.g., 123) -> {id}
 * - UUID patterns -> {uuid}
 * - MongoDB ObjectId (24-char hex) -> {objectId}
 * - Long alphanumeric/base64-like tokens -> {token}
 * 
 * Also supports collision-based collapsing: when multiple paths differ only
 * in one segment, they are collapsed into a single template.
 */
public class PathParameterizer {

    private static final Pattern NUMERIC_PATTERN = Pattern.compile("^\\d+$");
    private static final Pattern UUID_PATTERN = Pattern.compile(
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");
    private static final Pattern OBJECTID_PATTERN = Pattern.compile("^[0-9a-fA-F]{24}$");
    private static final Pattern TOKEN_PATTERN = Pattern.compile("^[A-Za-z0-9_\\-+/=.]{20,}$");

    // User-defined path template overrides: original path prefix -> template
    private final Map<String, String> userOverrides = new ConcurrentHashMap<>();

    // Tracks raw path -> parameterized template mappings for collision detection
    private final Map<String, Set<String>> templateToRawPaths = new ConcurrentHashMap<>();

    /**
     * Parameterizes a URL path by replacing dynamic segments with named parameters.
     */
    public String parameterize(String path) {
        if (path == null || path.isEmpty()) {
            return "/";
        }

        // Check user overrides first
        for (Map.Entry<String, String> override : userOverrides.entrySet()) {
            if (path.startsWith(override.getKey()) || path.equals(override.getKey())) {
                return override.getValue();
            }
        }

        String[] segments = path.split("/");
        StringBuilder result = new StringBuilder();

        for (int i = 0; i < segments.length; i++) {
            String segment = segments[i];
            if (segment.isEmpty()) {
                if (i == 0) continue; // leading slash
                result.append("/");
                continue;
            }

            result.append("/");
            String paramName = detectParameterType(segment);
            if (paramName != null) {
                result.append("{").append(paramName).append("}");
            } else {
                result.append(segment);
            }
        }

        String template = result.length() > 0 ? result.toString() : "/";

        // Track for collision detection
        templateToRawPaths.computeIfAbsent(template, k -> Collections.synchronizedSet(new LinkedHashSet<>())).add(path);

        return template;
    }

    /**
     * Detects if a URL segment is a dynamic parameter.
     * Returns the parameter name if dynamic, null if static.
     */
    private String detectParameterType(String segment) {
        if (NUMERIC_PATTERN.matcher(segment).matches()) {
            return "id";
        }
        if (UUID_PATTERN.matcher(segment).matches()) {
            return "uuid";
        }
        if (OBJECTID_PATTERN.matcher(segment).matches()) {
            return "objectId";
        }
        if (TOKEN_PATTERN.matcher(segment).matches()) {
            return "token";
        }
        return null;
    }

    /**
     * After recording, checks if any endpoints should be further collapsed.
     * For example, if /users/alice and /users/bob both exist as separate endpoints,
     * they should be collapsed into /users/{id}.
     */
    public void maybeCollapse(EndpointData newEndpoint, Map<String, EndpointData> allEndpoints) {
        String newTemplate = newEndpoint.getPathTemplate();
        String newMethod = newEndpoint.getMethod();

        // Find other endpoints with the same method and similar path structure
        for (Map.Entry<String, EndpointData> entry : allEndpoints.entrySet()) {
            EndpointData other = entry.getValue();
            if (other == newEndpoint) continue;
            if (!other.getMethod().equals(newMethod)) continue;

            String otherTemplate = other.getPathTemplate();
            String merged = tryMergeTemplates(newTemplate, otherTemplate);
            if (merged != null && !merged.equals(newTemplate) && !merged.equals(otherTemplate)) {
                // They can be collapsed! Update both to use the merged template.
                // However, we need to be careful not to over-merge.
                // Only merge if the templates differ in exactly one segment.
                newEndpoint.setPathTemplate(merged);
                // The caller (TrafficRecorder) would need to re-key this endpoint.
                // For now, we just update the template; the TrafficRecorder handles re-keying.
                break;
            }
        }
    }

    /**
     * Tries to merge two path templates that differ in exactly one segment.
     * Returns the merged template, or null if they can't be merged.
     */
    private String tryMergeTemplates(String templateA, String templateB) {
        String[] partsA = templateA.split("/");
        String[] partsB = templateB.split("/");

        if (partsA.length != partsB.length) {
            return null;
        }

        int diffCount = 0;
        int diffIndex = -1;

        for (int i = 0; i < partsA.length; i++) {
            if (!partsA[i].equals(partsB[i])) {
                diffCount++;
                diffIndex = i;
            }
        }

        // Only merge if exactly one segment differs
        if (diffCount != 1) {
            return null;
        }

        // Don't merge if both are already parameters
        if (partsA[diffIndex].startsWith("{") && partsB[diffIndex].startsWith("{")) {
            return null;
        }

        // At least one is a concrete value -> replace with parameter
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < partsA.length; i++) {
            if (i > 0 || !partsA[i].isEmpty()) {
                if (i > 0) result.append("/");
                if (i == diffIndex) {
                    // Use existing param name if one side already has one
                    if (partsA[i].startsWith("{")) {
                        result.append(partsA[i]);
                    } else if (partsB[i].startsWith("{")) {
                        result.append(partsB[i]);
                    } else {
                        result.append("{id}");
                    }
                } else {
                    result.append(partsA[i]);
                }
            }
        }

        String merged = result.toString();
        if (!merged.startsWith("/")) {
            merged = "/" + merged;
        }
        return merged;
    }

    // --- User Override Management ---

    public void addOverride(String pathPrefix, String template) {
        userOverrides.put(pathPrefix, template);
    }

    public void removeOverride(String pathPrefix) {
        userOverrides.remove(pathPrefix);
    }

    public Map<String, String> getUserOverrides() {
        return Collections.unmodifiableMap(userOverrides);
    }

    public Map<String, Set<String>> getTemplateToRawPaths() {
        return Collections.unmodifiableMap(templateToRawPaths);
    }
}
