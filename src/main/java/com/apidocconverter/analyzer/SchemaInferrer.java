package com.apidocconverter.analyzer;

import com.apidocconverter.model.SchemaNode;
import com.google.gson.*;

import java.util.Map;
import java.util.regex.Pattern;

/**
 * Infers JSON Schema (as SchemaNode) from JSON strings, form-encoded data,
 * and individual parameter values.
 */
public class SchemaInferrer {

    private static final Pattern UUID_PATTERN = Pattern.compile(
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");
    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "^[\\w.+-]+@[\\w.-]+\\.[a-zA-Z]{2,}$");
    private static final Pattern ISO_DATE_TIME_PATTERN = Pattern.compile(
            "^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}");
    private static final Pattern ISO_DATE_PATTERN = Pattern.compile(
            "^\\d{4}-\\d{2}-\\d{2}$");
    private static final Pattern URI_PATTERN = Pattern.compile(
            "^https?://");
    private static final Pattern IPV4_PATTERN = Pattern.compile(
            "^\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}$");

    /** Maximum nesting depth for schema inference. Prevents stack overflow on deeply nested JSON. */
    private static final int MAX_DEPTH = 10;

    /** Maximum number of properties to process per object. Prevents slow parsing of huge flat objects. */
    private static final int MAX_PROPERTIES = 50;

    private final Gson gson = new Gson();

    /**
     * Infers a SchemaNode from a JSON string (object, array, or primitive).
     */
    public SchemaNode infer(String jsonString) {
        if (jsonString == null || jsonString.trim().isEmpty()) {
            return null;
        }
        try {
            JsonElement element = JsonParser.parseString(jsonString.trim());
            return inferFromElement(element, 0);
        } catch (JsonSyntaxException e) {
            SchemaNode node = new SchemaNode("string");
            node.setExample(jsonString.length() > 100 ? jsonString.substring(0, 100) : jsonString);
            node.incrementObservationCount();
            return node;
        }
    }

    /**
     * Infers a SchemaNode from a Gson JsonElement (public convenience, starts at depth 0).
     */
    public SchemaNode inferFromElement(JsonElement element) {
        return inferFromElement(element, 0);
    }

    private SchemaNode inferFromElement(JsonElement element, int depth) {
        if (element == null || element.isJsonNull()) {
            SchemaNode node = new SchemaNode("null");
            node.incrementObservationCount();
            return node;
        }

        // Depth guard
        if (depth >= MAX_DEPTH) {
            SchemaNode node = new SchemaNode("object");
            node.incrementObservationCount();
            return node;
        }

        if (element.isJsonObject()) {
            return inferFromJsonObject(element.getAsJsonObject(), depth);
        }

        if (element.isJsonArray()) {
            return inferFromJsonArray(element.getAsJsonArray(), depth);
        }

        if (element.isJsonPrimitive()) {
            return inferFromPrimitive(element.getAsJsonPrimitive());
        }

        SchemaNode node = new SchemaNode("string");
        node.incrementObservationCount();
        return node;
    }

    private SchemaNode inferFromJsonObject(JsonObject obj, int depth) {
        SchemaNode node = new SchemaNode("object");
        node.incrementObservationCount();

        int count = 0;
        for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
            if (count >= MAX_PROPERTIES) break;
            String key = entry.getKey();
            SchemaNode childSchema = inferFromElement(entry.getValue(), depth + 1);
            node.addProperty(key, childSchema);
            node.addRequiredProperty(key);
            count++;
        }

        return node;
    }

    private SchemaNode inferFromJsonArray(JsonArray array, int depth) {
        SchemaNode node = new SchemaNode("array");
        node.incrementObservationCount();

        if (array.size() > 0) {
            SchemaNode itemsSchema = inferFromElement(array.get(0), depth + 1);
            SchemaMerger merger = new SchemaMerger();
            for (int i = 1; i < Math.min(array.size(), 5); i++) { // Sample up to 5 elements
                SchemaNode otherItem = inferFromElement(array.get(i), depth + 1);
                itemsSchema = merger.merge(itemsSchema, otherItem);
            }
            node.setItems(itemsSchema);
        }

        return node;
    }

    private SchemaNode inferFromPrimitive(JsonPrimitive primitive) {
        SchemaNode node = new SchemaNode();
        node.incrementObservationCount();

        if (primitive.isBoolean()) {
            node.setType("boolean");
            node.addObservedType("boolean");
            node.setExample(primitive.getAsBoolean());
        } else if (primitive.isNumber()) {
            Number num = primitive.getAsNumber();
            // Check if it's an integer or a float
            if (num.doubleValue() == Math.floor(num.doubleValue()) && !Double.isInfinite(num.doubleValue())) {
                long longVal = num.longValue();
                node.setType("integer");
                node.addObservedType("integer");
                if (longVal > Integer.MAX_VALUE || longVal < Integer.MIN_VALUE) {
                    node.setFormat("int64");
                } else {
                    node.setFormat("int32");
                }
                node.setExample(longVal);
            } else {
                node.setType("number");
                node.addObservedType("number");
                node.setFormat("double");
                node.setExample(num.doubleValue());
            }
        } else {
            // String
            String value = primitive.getAsString();
            node.setType("string");
            node.addObservedType("string");
            node.setFormat(detectStringFormat(value));
            node.setExample(value.length() > 200 ? value.substring(0, 200) : value);
        }

        return node;
    }

    /**
     * Detects the format of a string value (email, date-time, uuid, uri, ipv4).
     */
    public String detectStringFormat(String value) {
        if (value == null || value.isEmpty()) return null;

        if (UUID_PATTERN.matcher(value).matches()) return "uuid";
        if (EMAIL_PATTERN.matcher(value).matches()) return "email";
        if (ISO_DATE_TIME_PATTERN.matcher(value).matches()) return "date-time";
        if (ISO_DATE_PATTERN.matcher(value).matches()) return "date";
        if (URI_PATTERN.matcher(value).matches()) return "uri";
        if (IPV4_PATTERN.matcher(value).matches()) return "ipv4";

        return null;
    }

    /**
     * Infers a SchemaNode from a single string value (e.g., query parameter).
     */
    public SchemaNode inferFromValue(String value) {
        if (value == null || value.isEmpty()) {
            SchemaNode node = new SchemaNode("string");
            node.incrementObservationCount();
            return node;
        }

        // Try boolean
        if ("true".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value)) {
            SchemaNode node = new SchemaNode("boolean");
            node.setExample(Boolean.parseBoolean(value));
            node.incrementObservationCount();
            return node;
        }

        // Try integer
        try {
            long longVal = Long.parseLong(value);
            SchemaNode node = new SchemaNode("integer");
            if (longVal > Integer.MAX_VALUE || longVal < Integer.MIN_VALUE) {
                node.setFormat("int64");
            } else {
                node.setFormat("int32");
            }
            node.setExample(longVal);
            node.incrementObservationCount();
            return node;
        } catch (NumberFormatException ignored) {
        }

        // Try double
        try {
            double dVal = Double.parseDouble(value);
            SchemaNode node = new SchemaNode("number");
            node.setFormat("double");
            node.setExample(dVal);
            node.incrementObservationCount();
            return node;
        } catch (NumberFormatException ignored) {
        }

        // It's a string
        SchemaNode node = new SchemaNode("string");
        node.setFormat(detectStringFormat(value));
        node.setExample(value.length() > 200 ? value.substring(0, 200) : value);
        node.incrementObservationCount();
        return node;
    }

    /**
     * Infers a schema from URL-encoded form data.
     */
    public SchemaNode inferFromFormData(String formData) {
        if (formData == null || formData.trim().isEmpty()) {
            return null;
        }

        SchemaNode node = new SchemaNode("object");
        node.incrementObservationCount();

        String[] pairs = formData.split("&");
        for (String pair : pairs) {
            String[] parts = pair.split("=", 2);
            String key = urlDecode(parts[0]);
            String value = parts.length > 1 ? urlDecode(parts[1]) : "";

            if (!key.isEmpty()) {
                SchemaNode valueSchema = inferFromValue(value);
                node.addProperty(key, valueSchema);
                node.addRequiredProperty(key);
            }
        }

        return node;
    }

    private String urlDecode(String s) {
        try {
            return java.net.URLDecoder.decode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }
}
