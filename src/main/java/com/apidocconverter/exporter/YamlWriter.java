package com.apidocconverter.exporter;

import java.util.*;

/**
 * Lightweight YAML serializer for nested Map/List/String/Number/Boolean structures.
 * Produces valid YAML 1.2 output without external dependencies.
 *
 * Handles edge cases required for OpenAPI 3.0.3 specs:
 * - Empty maps -> {} (flow style)
 * - Empty lists -> [] (flow style)
 * - Nested maps inside list items (proper indentation)
 * - Multiline strings (block scalar with |)
 * - Special characters in keys and values (quoted)
 */
public class YamlWriter {

    private static final String INDENT = "  ";

    /**
     * Serializes a Map structure to a YAML string.
     */
    public String toYaml(Map<String, Object> map) {
        StringBuilder sb = new StringBuilder();
        writeMap(sb, map, 0, false);
        return sb.toString();
    }

    /**
     * Write a value. The caller has already written the key and ": ".
     * This method writes the value and a trailing newline.
     */
    @SuppressWarnings("unchecked")
    private void writeValue(StringBuilder sb, Object value, int indentLevel, boolean inlineStart) {
        if (value == null) {
            sb.append("null\n");
        } else if (value instanceof Map) {
            Map<String, Object> map = (Map<String, Object>) value;
            if (map.isEmpty()) {
                sb.append("{}\n");
            } else {
                sb.append("\n");
                writeMap(sb, map, indentLevel + 1, false);
            }
        } else if (value instanceof List) {
            List<Object> list = (List<Object>) value;
            if (list.isEmpty()) {
                sb.append("[]\n");
            } else {
                sb.append("\n");
                writeList(sb, list, indentLevel + 1);
            }
        } else if (value instanceof Boolean) {
            sb.append(value).append("\n");
        } else if (value instanceof Number) {
            sb.append(value).append("\n");
        } else {
            writeString(sb, value.toString(), indentLevel);
        }
    }

    /**
     * Writes a map at the given indent level.
     *
     * @param extraIndent if true, the first entry is already at the right position
     *                    (used for the first key after "- " in a list)
     */
    private void writeMap(StringBuilder sb, Map<String, Object> map, int indentLevel, boolean extraIndent) {
        String indent = getIndent(indentLevel);
        boolean first = true;
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            if (first && extraIndent) {
                // First entry is written inline after "- ", no indent needed
                first = false;
            } else {
                sb.append(indent);
            }
            sb.append(escapeKey(entry.getKey()));
            sb.append(": ");
            writeValue(sb, entry.getValue(), indentLevel, false);
        }
    }

    /**
     * Writes a list at the given indent level.
     */
    @SuppressWarnings("unchecked")
    private void writeList(StringBuilder sb, List<Object> list, int indentLevel) {
        String indent = getIndent(indentLevel);
        for (Object item : list) {
            if (item instanceof Map) {
                Map<String, Object> mapItem = (Map<String, Object>) item;
                if (mapItem.isEmpty()) {
                    sb.append(indent).append("- {}\n");
                } else {
                    // Write "- firstKey: firstValue" on the same line,
                    // then remaining keys indented under it.
                    sb.append(indent).append("- ");
                    Iterator<Map.Entry<String, Object>> it = mapItem.entrySet().iterator();

                    // First entry inline with dash
                    Map.Entry<String, Object> firstEntry = it.next();
                    sb.append(escapeKey(firstEntry.getKey())).append(": ");
                    writeValue(sb, firstEntry.getValue(), indentLevel + 1, false);

                    // Remaining entries indented to align under first key
                    String subIndent = indent + "  "; // 2 extra spaces to align past "- "
                    while (it.hasNext()) {
                        Map.Entry<String, Object> entry = it.next();
                        sb.append(subIndent);
                        sb.append(escapeKey(entry.getKey())).append(": ");
                        writeValue(sb, entry.getValue(), indentLevel + 1, false);
                    }
                }
            } else if (item instanceof List) {
                List<Object> subList = (List<Object>) item;
                if (subList.isEmpty()) {
                    sb.append(indent).append("- []\n");
                } else {
                    sb.append(indent).append("-\n");
                    writeList(sb, subList, indentLevel + 1);
                }
            } else if (item == null) {
                sb.append(indent).append("- null\n");
            } else if (item instanceof Boolean || item instanceof Number) {
                sb.append(indent).append("- ").append(item).append("\n");
            } else {
                sb.append(indent).append("- ");
                writeString(sb, item.toString(), indentLevel + 1);
            }
        }
    }

    private void writeString(StringBuilder sb, String value, int indentLevel) {
        if (value.isEmpty()) {
            sb.append("\"\"\n");
            return;
        }

        // Use block scalar for multiline strings, with correct indentation
        if (value.contains("\n")) {
            sb.append("|\n");
            String contentIndent = getIndent(indentLevel + 1);
            for (String line : value.split("\n", -1)) {
                if (line.isEmpty()) {
                    sb.append("\n");
                } else {
                    sb.append(contentIndent).append(line).append("\n");
                }
            }
            return;
        }

        // Always quote if needed
        if (needsQuoting(value)) {
            sb.append("\"").append(escapeString(value)).append("\"\n");
        } else {
            sb.append(value).append("\n");
        }
    }

    private boolean needsQuoting(String value) {
        if (value.isEmpty()) return true;

        // Contains non-ASCII characters (emojis, unicode, etc.)
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c > 127) return true;
        }

        // Starts with special indicator characters
        char first = value.charAt(0);
        if (first == '{' || first == '}' || first == '[' || first == ']'
                || first == ',' || first == '&' || first == '*' || first == '?'
                || first == '|' || first == '>' || first == '\'' || first == '"'
                || first == '%' || first == '@' || first == '`' || first == '!'
                || first == '#' || first == '-' || first == ' ' || first == '<') {
            return true;
        }

        // Contains characters that need quoting
        if (value.contains(": ") || value.contains(" #") || value.contains("\"")
                || value.contains("\\") || value.contains("\t") || value.contains("\r")
                || value.contains("<") || value.contains(">")) {
            return true;
        }

        // Ends with colon or whitespace
        if (value.endsWith(":") || value.endsWith(" ")) {
            return true;
        }

        // Looks like a boolean, null, or number
        String lower = value.toLowerCase();
        if ("true".equals(lower) || "false".equals(lower) || "null".equals(lower)
                || "yes".equals(lower) || "no".equals(lower) || "on".equals(lower)
                || "off".equals(lower) || "~".equals(value)) {
            return true;
        }

        // Looks like a number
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
        if (key.isEmpty() || needsQuoting(key) || key.contains(":")) {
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
