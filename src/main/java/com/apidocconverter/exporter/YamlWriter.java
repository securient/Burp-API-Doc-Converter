package com.apidocconverter.exporter;

import java.util.*;

/**
 * Lightweight YAML serializer for nested Map/List/String/Number/Boolean structures.
 * Produces valid YAML output without any external dependencies.
 */
public class YamlWriter {

    private static final String INDENT = "  ";

    /**
     * Serializes a Map structure to a YAML string.
     */
    public String toYaml(Map<String, Object> map) {
        StringBuilder sb = new StringBuilder();
        writeMap(sb, map, 0);
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    private void writeValue(StringBuilder sb, Object value, int indentLevel) {
        if (value == null) {
            sb.append("null\n");
        } else if (value instanceof Map) {
            sb.append("\n");
            writeMap(sb, (Map<String, Object>) value, indentLevel + 1);
        } else if (value instanceof List) {
            sb.append("\n");
            writeList(sb, (List<Object>) value, indentLevel + 1);
        } else if (value instanceof String) {
            writeString(sb, (String) value);
        } else if (value instanceof Boolean) {
            sb.append(value).append("\n");
        } else if (value instanceof Number) {
            sb.append(value).append("\n");
        } else {
            writeString(sb, value.toString());
        }
    }

    private void writeMap(StringBuilder sb, Map<String, Object> map, int indentLevel) {
        String indent = getIndent(indentLevel);
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            sb.append(indent);
            sb.append(escapeKey(entry.getKey()));
            sb.append(": ");
            writeValue(sb, entry.getValue(), indentLevel);
        }
    }

    private void writeList(StringBuilder sb, List<Object> list, int indentLevel) {
        String indent = getIndent(indentLevel);
        for (Object item : list) {
            sb.append(indent).append("- ");
            if (item instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> mapItem = (Map<String, Object>) item;
                // Write first entry inline with the dash
                boolean first = true;
                for (Map.Entry<String, Object> entry : mapItem.entrySet()) {
                    if (first) {
                        sb.append(escapeKey(entry.getKey())).append(": ");
                        writeValue(sb, entry.getValue(), indentLevel + 1);
                        first = false;
                    } else {
                        sb.append(indent).append("  ");
                        sb.append(escapeKey(entry.getKey())).append(": ");
                        writeValue(sb, entry.getValue(), indentLevel + 1);
                    }
                }
            } else if (item instanceof String) {
                writeString(sb, (String) item);
            } else if (item == null) {
                sb.append("null\n");
            } else {
                sb.append(item).append("\n");
            }
        }
    }

    private void writeString(StringBuilder sb, String value) {
        // Check if the string needs quoting
        if (needsQuoting(value)) {
            sb.append("\"");
            sb.append(escapeString(value));
            sb.append("\"\n");
        } else {
            sb.append(value).append("\n");
        }
    }

    private boolean needsQuoting(String value) {
        if (value.isEmpty()) return true;
        if (value.contains(":") || value.contains("#") || value.contains("\"")
                || value.contains("'") || value.contains("\n") || value.contains("\\")
                || value.contains("{") || value.contains("}") || value.contains("[")
                || value.contains("]") || value.contains(",") || value.contains("&")
                || value.contains("*") || value.contains("?") || value.contains("|")
                || value.contains(">") || value.contains("!") || value.contains("%")
                || value.contains("@") || value.contains("`")) {
            return true;
        }
        // Quote if it looks like a boolean or null
        String lower = value.toLowerCase();
        if ("true".equals(lower) || "false".equals(lower) || "null".equals(lower)
                || "yes".equals(lower) || "no".equals(lower)) {
            return true;
        }
        // Quote if it starts/ends with whitespace
        if (value.startsWith(" ") || value.endsWith(" ")) return true;
        // Quote if it could be parsed as a number
        try {
            Double.parseDouble(value);
            return true;
        } catch (NumberFormatException ignored) {
        }
        return false;
    }

    private String escapeString(String value) {
        return value.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }

    private String escapeKey(String key) {
        if (needsQuoting(key)) {
            return "\"" + escapeString(key) + "\"";
        }
        return key;
    }

    private String getIndent(int level) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < level; i++) {
            sb.append(INDENT);
        }
        return sb.toString();
    }
}
