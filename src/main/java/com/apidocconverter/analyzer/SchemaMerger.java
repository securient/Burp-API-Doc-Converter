package com.apidocconverter.analyzer;

import com.apidocconverter.model.SchemaNode;

import java.util.*;

/**
 * Merges two SchemaNodes from separate observations into a unified schema.
 * Handles:
 * - Union of properties (for objects)
 * - Required field inference (present in all observations = required)
 * - Type widening on conflicts (int + string -> string)
 * - Array item merging
 * - Enum detection (few distinct values over many observations)
 */
public class SchemaMerger {

    private static final int ENUM_MAX_VALUES = 10;
    private static final int ENUM_MIN_OBSERVATIONS = 5;

    /**
     * Merges two schemas into one unified schema.
     * The merged schema is a superset of both inputs.
     */
    public SchemaNode merge(SchemaNode a, SchemaNode b) {
        if (a == null) return b;
        if (b == null) return a;

        SchemaNode merged = new SchemaNode();
        merged.setObservationCount(a.getObservationCount() + b.getObservationCount());

        // Track all observed types
        merged.getObservedTypes().addAll(a.getObservedTypes());
        merged.getObservedTypes().addAll(b.getObservedTypes());

        // Resolve type
        String resolvedType = resolveType(a.getType(), b.getType());
        merged.setType(resolvedType);

        // Merge format
        merged.setFormat(mergeFormat(a.getFormat(), b.getFormat()));

        // Keep first example seen
        merged.setExample(a.getExample() != null ? a.getExample() : b.getExample());

        // Merge based on resolved type
        if ("object".equals(resolvedType)) {
            mergeObjectProperties(a, b, merged);
        } else if ("array".equals(resolvedType)) {
            mergeArrayItems(a, b, merged);
        }

        // Merge enum values
        mergeEnumValues(a, b, merged);

        return merged;
    }

    /**
     * Resolves the type when two different types have been observed.
     * Priority: object > array > string > number > integer > boolean > null
     */
    private String resolveType(String typeA, String typeB) {
        if (typeA == null) return typeB;
        if (typeB == null) return typeA;
        if (typeA.equals(typeB)) return typeA;

        // If one is null type, prefer the other
        if ("null".equals(typeA)) return typeB;
        if ("null".equals(typeB)) return typeA;

        // integer + number -> number
        if (("integer".equals(typeA) && "number".equals(typeB))
                || ("number".equals(typeA) && "integer".equals(typeB))) {
            return "number";
        }

        // Any other conflict -> widen to string
        if (!typeA.equals(typeB)) {
            // If both are complex types (object/array), keep the first
            if ("object".equals(typeA) || "object".equals(typeB)) return "object";
            if ("array".equals(typeA) || "array".equals(typeB)) return "array";
            return "string";
        }

        return typeA;
    }

    private String mergeFormat(String formatA, String formatB) {
        if (formatA == null) return formatB;
        if (formatB == null) return formatA;
        if (formatA.equals(formatB)) return formatA;
        // Conflicting formats: drop the format
        return null;
    }

    private void mergeObjectProperties(SchemaNode a, SchemaNode b, SchemaNode merged) {
        Map<String, SchemaNode> propsA = a.getProperties();
        Map<String, SchemaNode> propsB = b.getProperties();

        Set<String> allKeys = new LinkedHashSet<>();
        allKeys.addAll(propsA.keySet());
        allKeys.addAll(propsB.keySet());

        Set<String> requiredA = a.getRequiredProperties();
        Set<String> requiredB = b.getRequiredProperties();

        for (String key : allKeys) {
            SchemaNode childA = propsA.get(key);
            SchemaNode childB = propsB.get(key);

            if (childA != null && childB != null) {
                // Both schemas have this property -> merge recursively
                merged.addProperty(key, merge(childA, childB));
                // Required only if present in both observations' required sets
                if (requiredA.contains(key) && requiredB.contains(key)) {
                    merged.addRequiredProperty(key);
                }
            } else if (childA != null) {
                merged.addProperty(key, childA);
                // Not required since it's missing from schema B
            } else {
                merged.addProperty(key, childB);
                // Not required since it's missing from schema A
            }
        }
    }

    private void mergeArrayItems(SchemaNode a, SchemaNode b, SchemaNode merged) {
        SchemaNode itemsA = a.getItems();
        SchemaNode itemsB = b.getItems();

        if (itemsA != null && itemsB != null) {
            merged.setItems(merge(itemsA, itemsB));
        } else if (itemsA != null) {
            merged.setItems(itemsA);
        } else if (itemsB != null) {
            merged.setItems(itemsB);
        }
    }

    private void mergeEnumValues(SchemaNode a, SchemaNode b, SchemaNode merged) {
        Set<String> allValues = new LinkedHashSet<>();
        allValues.addAll(a.getEnumValues());
        allValues.addAll(b.getEnumValues());

        if (!allValues.isEmpty()) {
            merged.setEnumValues(allValues);
        }
    }

    /**
     * After many observations, checks if a string field should be marked as an enum.
     * Call this periodically on endpoint schemas.
     */
    public void detectEnums(SchemaNode schema, Map<String, Set<String>> observedValues) {
        if (schema == null || !"object".equals(schema.getType())) return;

        for (Map.Entry<String, SchemaNode> entry : schema.getProperties().entrySet()) {
            String key = entry.getKey();
            SchemaNode propSchema = entry.getValue();

            if ("string".equals(propSchema.getType())) {
                Set<String> values = observedValues.get(key);
                if (values != null
                        && values.size() <= ENUM_MAX_VALUES
                        && propSchema.getObservationCount() >= ENUM_MIN_OBSERVATIONS) {
                    propSchema.setEnumValues(values);
                }
            }
        }
    }
}
