package com.apidocconverter.model;

import java.util.*;

/**
 * Recursive tree node representing an inferred JSON Schema.
 * Supports object, array, string, integer, number, boolean, and null types.
 */
public class SchemaNode {

    private String type; // "object", "array", "string", "integer", "number", "boolean", "null"
    private Map<String, SchemaNode> properties; // for objects
    private Set<String> requiredProperties; // for objects
    private SchemaNode items; // for arrays
    private Set<String> enumValues; // for enums
    private String format; // "email", "date-time", "uuid", "uri", "ipv4", "int64", etc.
    private Object example;
    private int observationCount; // how many times this node was observed
    private Set<String> observedTypes; // all types seen at this position (for merging)

    public SchemaNode() {
        this.properties = new LinkedHashMap<>();
        this.requiredProperties = new LinkedHashSet<>();
        this.enumValues = new LinkedHashSet<>();
        this.observedTypes = new LinkedHashSet<>();
        this.observationCount = 0;
    }

    public SchemaNode(String type) {
        this();
        this.type = type;
        if (type != null) {
            this.observedTypes.add(type);
        }
    }

    // --- Getters and Setters ---

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public Map<String, SchemaNode> getProperties() {
        return properties;
    }

    public void setProperties(Map<String, SchemaNode> properties) {
        this.properties = properties;
    }

    public Set<String> getRequiredProperties() {
        return requiredProperties;
    }

    public void setRequiredProperties(Set<String> requiredProperties) {
        this.requiredProperties = requiredProperties;
    }

    public SchemaNode getItems() {
        return items;
    }

    public void setItems(SchemaNode items) {
        this.items = items;
    }

    public Set<String> getEnumValues() {
        return enumValues;
    }

    public void setEnumValues(Set<String> enumValues) {
        this.enumValues = enumValues;
    }

    public String getFormat() {
        return format;
    }

    public void setFormat(String format) {
        this.format = format;
    }

    public Object getExample() {
        return example;
    }

    public void setExample(Object example) {
        this.example = example;
    }

    public int getObservationCount() {
        return observationCount;
    }

    public void setObservationCount(int observationCount) {
        this.observationCount = observationCount;
    }

    public void incrementObservationCount() {
        this.observationCount++;
    }

    public Set<String> getObservedTypes() {
        return observedTypes;
    }

    public void addObservedType(String type) {
        this.observedTypes.add(type);
    }

    public void addProperty(String name, SchemaNode schema) {
        this.properties.put(name, schema);
    }

    public void addRequiredProperty(String name) {
        this.requiredProperties.add(name);
    }

    public void addEnumValue(String value) {
        this.enumValues.add(value);
    }

    /**
     * Converts this schema node to a Map suitable for JSON/YAML serialization.
     */
    /**
     * Converts this schema node to a Map suitable for OpenAPI 3.0.3 JSON/YAML serialization.
     * Handles compliance rules:
     * - "null" type is not valid in OpenAPI 3.0.3, converted to nullable string
     * - "array" type must always have "items", defaults to empty schema if missing
     */
    public Map<String, Object> toMap() {
        Map<String, Object> map = new LinkedHashMap<>();

        // OpenAPI 3.0.3 does not support "null" as a type.
        // Convert to "string" with "nullable: true".
        String outputType = type;
        if ("null".equals(type)) {
            outputType = "string";
            map.put("nullable", true);
        }

        if (outputType != null) {
            map.put("type", outputType);
        }
        if (format != null) {
            map.put("format", format);
        }
        if (!enumValues.isEmpty()) {
            map.put("enum", new ArrayList<>(enumValues));
        }
        if ("object".equals(outputType) && !properties.isEmpty()) {
            Map<String, Object> propsMap = new LinkedHashMap<>();
            for (Map.Entry<String, SchemaNode> entry : properties.entrySet()) {
                propsMap.put(entry.getKey(), entry.getValue().toMap());
            }
            map.put("properties", propsMap);
            if (!requiredProperties.isEmpty()) {
                map.put("required", new ArrayList<>(requiredProperties));
            }
        }
        if ("array".equals(outputType)) {
            // OpenAPI 3.0.3 requires "items" for array types. Always include it.
            if (items != null) {
                map.put("items", items.toMap());
            } else {
                // Empty schema: accepts any type
                map.put("items", new LinkedHashMap<>());
            }
        }
        if (example != null) {
            map.put("example", example);
        }
        return map;
    }
}
