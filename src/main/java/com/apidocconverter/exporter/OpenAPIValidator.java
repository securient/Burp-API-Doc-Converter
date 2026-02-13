package com.apidocconverter.exporter;

import java.util.*;

/**
 * Validates and auto-fixes an OpenAPI 3.0.3 spec (as a Map tree) before export.
 *
 * Checks for:
 * - Array schemas missing "items" (auto-fixes with empty schema)
 * - Invalid type values (auto-fixes "null" -> "string" + nullable)
 * - Missing required top-level fields
 * - Empty paths
 * - Security schemes defined but never referenced
 *
 * Returns a list of warnings/fixes applied so the user knows what was corrected.
 */
public class OpenAPIValidator {

    private static final Set<String> VALID_TYPES = new HashSet<>(Arrays.asList(
            "array", "boolean", "integer", "number", "object", "string"
    ));

    private final List<String> warnings = new ArrayList<>();
    private int fixCount = 0;

    /**
     * Validates and auto-fixes the spec in place. Returns a report of issues found.
     */
    @SuppressWarnings("unchecked")
    public ValidationResult validate(Map<String, Object> spec) {
        warnings.clear();
        fixCount = 0;

        // Check required top-level fields
        if (!spec.containsKey("openapi")) {
            warnings.add("Missing 'openapi' version field");
        }
        if (!spec.containsKey("info")) {
            warnings.add("Missing 'info' section");
        }
        if (!spec.containsKey("paths")) {
            warnings.add("Missing 'paths' section");
        }

        // Validate paths
        Object pathsObj = spec.get("paths");
        if (pathsObj instanceof Map) {
            Map<String, Object> paths = (Map<String, Object>) pathsObj;
            if (paths.isEmpty()) {
                warnings.add("'paths' section is empty -- no endpoints captured");
            }
            for (Map.Entry<String, Object> pathEntry : paths.entrySet()) {
                if (pathEntry.getValue() instanceof Map) {
                    Map<String, Object> pathItem = (Map<String, Object>) pathEntry.getValue();
                    for (Map.Entry<String, Object> methodEntry : pathItem.entrySet()) {
                        if (methodEntry.getValue() instanceof Map) {
                            validateOperation((Map<String, Object>) methodEntry.getValue(),
                                    pathEntry.getKey() + " " + methodEntry.getKey().toUpperCase());
                        }
                    }
                }
            }
        }

        // Validate components/securitySchemes
        Object componentsObj = spec.get("components");
        if (componentsObj instanceof Map) {
            Map<String, Object> components = (Map<String, Object>) componentsObj;
            Object schemesObj = components.get("securitySchemes");
            if (schemesObj instanceof Map) {
                Map<String, Object> schemes = (Map<String, Object>) schemesObj;
                checkUnusedSecuritySchemes(spec, schemes);
            }
        }

        return new ValidationResult(warnings, fixCount);
    }

    @SuppressWarnings("unchecked")
    private void validateOperation(Map<String, Object> operation, String context) {
        // Validate parameters
        Object paramsObj = operation.get("parameters");
        if (paramsObj instanceof List) {
            for (Object paramObj : (List<Object>) paramsObj) {
                if (paramObj instanceof Map) {
                    Map<String, Object> param = (Map<String, Object>) paramObj;
                    Object schemaObj = param.get("schema");
                    if (schemaObj instanceof Map) {
                        fixSchema((Map<String, Object>) schemaObj, context + " param:" + param.get("name"));
                    }
                }
            }
        }

        // Validate requestBody
        Object reqBodyObj = operation.get("requestBody");
        if (reqBodyObj instanceof Map) {
            Map<String, Object> reqBody = (Map<String, Object>) reqBodyObj;
            validateContent(reqBody, context + " requestBody");
        }

        // Validate responses
        Object responsesObj = operation.get("responses");
        if (responsesObj instanceof Map) {
            Map<String, Object> responses = (Map<String, Object>) responsesObj;
            for (Map.Entry<String, Object> respEntry : responses.entrySet()) {
                if (respEntry.getValue() instanceof Map) {
                    validateContent((Map<String, Object>) respEntry.getValue(),
                            context + " response:" + respEntry.getKey());
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void validateContent(Map<String, Object> container, String context) {
        Object contentObj = container.get("content");
        if (contentObj instanceof Map) {
            Map<String, Object> content = (Map<String, Object>) contentObj;
            for (Map.Entry<String, Object> mediaEntry : content.entrySet()) {
                if (mediaEntry.getValue() instanceof Map) {
                    Map<String, Object> mediaType = (Map<String, Object>) mediaEntry.getValue();
                    Object schemaObj = mediaType.get("schema");
                    if (schemaObj instanceof Map) {
                        fixSchema((Map<String, Object>) schemaObj, context + " " + mediaEntry.getKey());
                    }
                }
            }
        }
    }

    /**
     * Recursively validates and fixes a schema node.
     */
    @SuppressWarnings("unchecked")
    private void fixSchema(Map<String, Object> schema, String context) {
        Object typeObj = schema.get("type");
        if (typeObj instanceof String) {
            String type = (String) typeObj;

            // Fix invalid types
            if (!VALID_TYPES.contains(type)) {
                if ("null".equals(type)) {
                    schema.put("type", "string");
                    schema.put("nullable", true);
                    fixCount++;
                } else {
                    warnings.add(context + ": Invalid type '" + type + "', replaced with 'string'");
                    schema.put("type", "string");
                    fixCount++;
                }
            }

            // Fix array without items
            if ("array".equals(type) && !schema.containsKey("items")) {
                schema.put("items", new LinkedHashMap<>());
                fixCount++;
            }
        }

        // Recurse into properties
        Object propsObj = schema.get("properties");
        if (propsObj instanceof Map) {
            Map<String, Object> props = (Map<String, Object>) propsObj;
            for (Map.Entry<String, Object> propEntry : props.entrySet()) {
                if (propEntry.getValue() instanceof Map) {
                    fixSchema((Map<String, Object>) propEntry.getValue(), context + "." + propEntry.getKey());
                }
            }
        }

        // Recurse into items
        Object itemsObj = schema.get("items");
        if (itemsObj instanceof Map) {
            fixSchema((Map<String, Object>) itemsObj, context + ".items");
        }
    }

    @SuppressWarnings("unchecked")
    private void checkUnusedSecuritySchemes(Map<String, Object> spec, Map<String, Object> schemes) {
        Set<String> usedSchemes = new HashSet<>();

        // Check global security
        Object globalSecurity = spec.get("security");
        if (globalSecurity instanceof List) {
            collectUsedSchemes((List<Object>) globalSecurity, usedSchemes);
        }

        // Check per-operation security
        Object pathsObj = spec.get("paths");
        if (pathsObj instanceof Map) {
            Map<String, Object> paths = (Map<String, Object>) pathsObj;
            for (Object pathItemObj : paths.values()) {
                if (pathItemObj instanceof Map) {
                    for (Object operationObj : ((Map<String, Object>) pathItemObj).values()) {
                        if (operationObj instanceof Map) {
                            Object opSecurity = ((Map<String, Object>) operationObj).get("security");
                            if (opSecurity instanceof List) {
                                collectUsedSchemes((List<Object>) opSecurity, usedSchemes);
                            }
                        }
                    }
                }
            }
        }

        for (String schemeName : schemes.keySet()) {
            if (!usedSchemes.contains(schemeName)) {
                warnings.add("Security scheme '" + schemeName + "' is defined but never referenced by any operation");
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void collectUsedSchemes(List<Object> securityList, Set<String> usedSchemes) {
        for (Object item : securityList) {
            if (item instanceof Map) {
                usedSchemes.addAll(((Map<String, Object>) item).keySet());
            }
        }
    }

    /**
     * Result of validation including warnings and auto-fix count.
     */
    public static class ValidationResult {
        private final List<String> warnings;
        private final int fixCount;

        public ValidationResult(List<String> warnings, int fixCount) {
            this.warnings = Collections.unmodifiableList(new ArrayList<>(warnings));
            this.fixCount = fixCount;
        }

        public List<String> getWarnings() {
            return warnings;
        }

        public int getFixCount() {
            return fixCount;
        }

        public boolean isValid() {
            return warnings.isEmpty();
        }

        public boolean hasFixes() {
            return fixCount > 0;
        }

        public String toSummary() {
            if (isValid() && !hasFixes()) {
                return "OpenAPI spec is valid.";
            }
            StringBuilder sb = new StringBuilder();
            if (hasFixes()) {
                sb.append("Auto-fixed ").append(fixCount).append(" issue(s).\n");
            }
            if (!isValid()) {
                sb.append("Warnings:\n");
                for (String w : warnings) {
                    sb.append("  - ").append(w).append("\n");
                }
            }
            return sb.toString();
        }
    }
}
