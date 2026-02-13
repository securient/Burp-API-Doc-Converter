package com.apidocconverter.ui;

import com.apidocconverter.model.*;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.util.*;
import java.util.List;
import java.util.LinkedHashMap;

/**
 * Panel showing detailed information about a selected endpoint:
 * request schema, response schema, auth info, parameters, and GraphQL operations.
 */
public class EndpointDetailPanel extends JPanel {

    private static final Set<String> SENSITIVE_FIELD_NAMES = new HashSet<>(Arrays.asList(
            "password", "passwd", "pass", "pwd", "secret", "token", "access_token",
            "refresh_token", "api_key", "apikey", "api_secret", "private_key",
            "credit_card", "creditcard", "card_number", "cvv", "cvc", "ssn",
            "social_security", "auth_token", "session_token", "jwt", "bearer",
            "authorization", "credentials", "pin", "otp", "mfa_code", "totp",
            "client_secret", "signing_key", "encryption_key"
    ));

    private final JTabbedPane tabbedPane;
    private final JTextArea requestSchemaArea;
    private final JTextArea responseSchemaArea;
    private final JTextArea authInfoArea;
    private final JTextArea parametersArea;
    private final JTextArea graphqlArea;
    private final JTextArea curlArea;
    private final JTextArea sensitiveDataArea;
    private final Gson gson;

    public EndpointDetailPanel() {
        super(new BorderLayout());
        this.gson = new GsonBuilder().setPrettyPrinting().serializeNulls().create();

        tabbedPane = new JTabbedPane();

        requestSchemaArea = createTextArea();
        responseSchemaArea = createTextArea();
        authInfoArea = createTextArea();
        parametersArea = createTextArea();
        graphqlArea = createTextArea();
        curlArea = createTextArea();
        sensitiveDataArea = createTextArea();

        tabbedPane.addTab("Request Schema", new JScrollPane(requestSchemaArea));
        tabbedPane.addTab("Response Schema", new JScrollPane(responseSchemaArea));
        tabbedPane.addTab("Parameters", new JScrollPane(parametersArea));
        tabbedPane.addTab("Auth", new JScrollPane(authInfoArea));
        tabbedPane.addTab("GraphQL", new JScrollPane(graphqlArea));

        // cURL tab with copy button
        JPanel curlPanel = new JPanel(new BorderLayout());
        curlPanel.add(new JScrollPane(curlArea), BorderLayout.CENTER);
        JButton copyCurlButton = new JButton("Copy cURL to Clipboard");
        copyCurlButton.addActionListener(e -> {
            String text = curlArea.getText();
            if (text != null && !text.isEmpty()) {
                java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                        .setContents(new StringSelection(text), null);
                copyCurlButton.setText("Copied!");
                javax.swing.Timer resetTimer = new javax.swing.Timer(2000, ev -> copyCurlButton.setText("Copy cURL to Clipboard"));
                resetTimer.setRepeats(false);
                resetTimer.start();
            }
        });
        JPanel curlButtonPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        curlButtonPanel.add(copyCurlButton);
        curlPanel.add(curlButtonPanel, BorderLayout.SOUTH);
        tabbedPane.addTab("cURL", curlPanel);

        // Sensitive data tab
        tabbedPane.addTab("Sensitive Data", new JScrollPane(sensitiveDataArea));

        add(tabbedPane, BorderLayout.CENTER);
    }

    private JTextArea createTextArea() {
        JTextArea area = new JTextArea();
        area.setEditable(false);
        area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        return area;
    }

    /**
     * Displays details for the selected endpoint.
     */
    public void showEndpoint(EndpointData endpoint) {
        if (endpoint == null) {
            clearAll();
            return;
        }

        // Request body schema
        if (endpoint.getRequestBodySchema() != null) {
            requestSchemaArea.setText(gson.toJson(endpoint.getRequestBodySchema().toMap()));
        } else {
            requestSchemaArea.setText("No request body schema captured.");
        }

        // Response schemas
        StringBuilder responseSb = new StringBuilder();
        if (!endpoint.getResponseSchemas().isEmpty()) {
            for (Map.Entry<Integer, SchemaNode> entry : endpoint.getResponseSchemas().entrySet()) {
                responseSb.append("--- Status ").append(entry.getKey()).append(" ---\n");
                responseSb.append(gson.toJson(entry.getValue().toMap()));
                responseSb.append("\n\n");
            }
        } else {
            responseSb.append("No response schemas captured.");
        }
        responseSchemaArea.setText(responseSb.toString());

        // Parameters
        StringBuilder paramsSb = new StringBuilder();
        appendParameters(paramsSb, "Path Parameters", endpoint.getPathParameters());
        appendParameters(paramsSb, "Query Parameters", endpoint.getQueryParameters());
        appendParameters(paramsSb, "Header Parameters", endpoint.getHeaderParameters());
        if (paramsSb.length() == 0) {
            paramsSb.append("No parameters captured.");
        }
        parametersArea.setText(paramsSb.toString());

        // Auth info
        StringBuilder authSb = new StringBuilder();
        AuthInfo auth = endpoint.getAuthInfo();
        authSb.append("Detected Authentication:\n");
        authSb.append("  Types: ").append(auth.toDisplayString()).append("\n");
        if (auth.getApiKeyHeaderName() != null) {
            authSb.append("  API Key Header: ").append(auth.getApiKeyHeaderName()).append("\n");
        }
        if (auth.getApiKeyQueryParamName() != null) {
            authSb.append("  API Key Query Param: ").append(auth.getApiKeyQueryParamName()).append("\n");
        }
        if (!auth.getCsrfHeaderNames().isEmpty()) {
            authSb.append("  CSRF Headers: ").append(String.join(", ", auth.getCsrfHeaderNames())).append("\n");
        }
        authInfoArea.setText(authSb.toString());

        // GraphQL
        if (endpoint.isGraphQL() && !endpoint.getGraphqlOperations().isEmpty()) {
            StringBuilder gqlSb = new StringBuilder();
            for (GraphQLOperationData op : endpoint.getGraphqlOperations()) {
                gqlSb.append("--- ").append(op.getOperationType().getDisplayName());
                if (op.getOperationName() != null) {
                    gqlSb.append(": ").append(op.getOperationName());
                }
                gqlSb.append(" (").append(op.getHitCount()).append(" hits) ---\n");

                if (!op.getVariables().isEmpty()) {
                    gqlSb.append("Variables:\n");
                    for (Map.Entry<String, SchemaNode> var : op.getVariables().entrySet()) {
                        gqlSb.append("  $").append(var.getKey()).append(": ");
                        gqlSb.append(var.getValue().getType());
                        if (var.getValue().getFormat() != null) {
                            gqlSb.append(" (").append(var.getValue().getFormat()).append(")");
                        }
                        gqlSb.append("\n");
                    }
                }

                if (op.getResponseSchema() != null) {
                    gqlSb.append("Response Schema:\n");
                    gqlSb.append(gson.toJson(op.getResponseSchema().toMap()));
                    gqlSb.append("\n");
                }

                gqlSb.append("\nRaw Query:\n").append(op.getRawQuery()).append("\n\n");
            }
            graphqlArea.setText(gqlSb.toString());
            // Show GraphQL tab
            tabbedPane.setEnabledAt(4, true);
        } else {
            graphqlArea.setText("Not a GraphQL endpoint.");
            tabbedPane.setEnabledAt(4, false);
        }

        // cURL command
        curlArea.setText(generateCurlCommand(endpoint));

        // Sensitive data analysis
        sensitiveDataArea.setText(analyzeSensitiveData(endpoint));

        // Scroll to top
        requestSchemaArea.setCaretPosition(0);
        responseSchemaArea.setCaretPosition(0);
        parametersArea.setCaretPosition(0);
        authInfoArea.setCaretPosition(0);
        graphqlArea.setCaretPosition(0);
        curlArea.setCaretPosition(0);
        sensitiveDataArea.setCaretPosition(0);
    }

    private void appendParameters(StringBuilder sb, String title, Map<String, ParameterData> params) {
        if (params.isEmpty()) return;
        sb.append("--- ").append(title).append(" ---\n");
        for (Map.Entry<String, ParameterData> entry : params.entrySet()) {
            ParameterData p = entry.getValue();
            sb.append("  ").append(p.getName());
            sb.append(" (").append(p.getSchema().getType());
            if (p.getSchema().getFormat() != null) {
                sb.append(", format: ").append(p.getSchema().getFormat());
            }
            sb.append(")");
            if (p.isRequired()) sb.append(" [required]");
            sb.append(" - observed ").append(p.getObservationCount()).append(" times");
            if (p.getExample() != null) {
                sb.append(", example: ").append(p.getExample());
            }
            sb.append("\n");
        }
        sb.append("\n");
    }

    /**
     * Generates a cURL command for the given endpoint.
     */
    private String generateCurlCommand(EndpointData endpoint) {
        StringBuilder curl = new StringBuilder();
        String baseUrl = endpoint.getBaseUrl() != null ? endpoint.getBaseUrl() : "https://" + endpoint.getHost();
        String url = baseUrl + endpoint.getPathTemplate();

        curl.append("curl");

        // Method
        if (!"GET".equals(endpoint.getMethod())) {
            curl.append(" -X ").append(endpoint.getMethod());
        }

        // URL (with query params as placeholders)
        StringBuilder urlWithParams = new StringBuilder(url);
        if (!endpoint.getQueryParameters().isEmpty()) {
            urlWithParams.append("?");
            boolean first = true;
            for (Map.Entry<String, ParameterData> entry : endpoint.getQueryParameters().entrySet()) {
                if (!first) urlWithParams.append("&");
                Object ex = entry.getValue().getExample();
                urlWithParams.append(entry.getKey()).append("=").append(ex != null ? ex : "<value>");
                first = false;
            }
        }
        curl.append(" '").append(urlWithParams).append("'");

        // Content-Type header
        if (!endpoint.getRequestContentTypes().isEmpty()) {
            String ct = endpoint.getRequestContentTypes().iterator().next();
            if (ct != null) {
                curl.append(" \\\n  -H 'Content-Type: ").append(ct).append("'");
            }
        }

        // Auth headers
        AuthInfo auth = endpoint.getAuthInfo();
        for (AuthInfo.AuthType type : auth.getDetectedTypes()) {
            switch (type) {
                case BEARER_TOKEN:
                    curl.append(" \\\n  -H 'Authorization: Bearer <TOKEN>'");
                    break;
                case BASIC_AUTH:
                    curl.append(" \\\n  -H 'Authorization: Basic <BASE64_CREDENTIALS>'");
                    break;
                case API_KEY_HEADER:
                    String headerName = auth.getApiKeyHeaderName() != null ? auth.getApiKeyHeaderName() : "X-API-Key";
                    curl.append(" \\\n  -H '").append(headerName).append(": <API_KEY>'");
                    break;
                case COOKIE_SESSION:
                    curl.append(" \\\n  -H 'Cookie: session=<SESSION_VALUE>'");
                    break;
                case CSRF_TOKEN:
                    for (String csrfHeader : auth.getCsrfHeaderNames()) {
                        curl.append(" \\\n  -H '").append(csrfHeader).append(": <CSRF_TOKEN>'");
                    }
                    break;
                default:
                    break;
            }
        }

        // Request body
        if (endpoint.getRequestBodySchema() != null && endpoint.isStateChanging()) {
            String ct = endpoint.getRequestContentTypes().isEmpty() ? "application/json"
                    : endpoint.getRequestContentTypes().iterator().next();
            if ("application/json".equals(ct)) {
                Object exampleBody = buildExampleValue(endpoint.getRequestBodySchema());
                String bodyJson = gson.toJson(exampleBody);
                curl.append(" \\\n  -d '").append(bodyJson).append("'");
            } else if ("application/x-www-form-urlencoded".equals(ct)) {
                StringBuilder formData = new StringBuilder();
                for (Map.Entry<String, SchemaNode> prop : endpoint.getRequestBodySchema().getProperties().entrySet()) {
                    if (formData.length() > 0) formData.append("&");
                    Object ex = prop.getValue().getExample();
                    formData.append(prop.getKey()).append("=").append(ex != null ? ex : "<value>");
                }
                curl.append(" \\\n  -d '").append(formData).append("'");
            }
        }

        return curl.toString();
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
                if (schema.getItems() != null) arr.add(buildExampleValue(schema.getItems()));
                return arr;
            case "integer": return 0;
            case "number": return 0.0;
            case "boolean": return false;
            default:
                if (!schema.getEnumValues().isEmpty()) return schema.getEnumValues().iterator().next();
                return "<value>";
        }
    }

    /**
     * Analyzes an endpoint for sensitive data exposure.
     * Checks field names in request/response schemas against known sensitive patterns.
     */
    private String analyzeSensitiveData(EndpointData endpoint) {
        StringBuilder sb = new StringBuilder();
        List<String> requestFindings = new ArrayList<>();
        List<String> responseFindings = new ArrayList<>();

        // Check request body schema
        if (endpoint.getRequestBodySchema() != null) {
            findSensitiveFields(endpoint.getRequestBodySchema(), "", requestFindings);
        }

        // Check query parameters
        for (String paramName : endpoint.getQueryParameters().keySet()) {
            if (isSensitiveFieldName(paramName)) {
                requestFindings.add("Query parameter: " + paramName);
            }
        }

        // Check response schemas
        for (Map.Entry<Integer, SchemaNode> entry : endpoint.getResponseSchemas().entrySet()) {
            List<String> statusFindings = new ArrayList<>();
            findSensitiveFields(entry.getValue(), "", statusFindings);
            for (String finding : statusFindings) {
                responseFindings.add("[Status " + entry.getKey() + "] " + finding);
            }
        }

        if (requestFindings.isEmpty() && responseFindings.isEmpty()) {
            sb.append("No sensitive data patterns detected in this endpoint.\n\n");
            sb.append("Checked for: passwords, tokens, API keys, credit card fields,\n");
            sb.append("SSN, PII identifiers, secrets, and credentials.\n");
        } else {
            if (!requestFindings.isEmpty()) {
                sb.append("=== SENSITIVE DATA IN REQUEST ===\n");
                sb.append("WARNING: The following fields may contain sensitive data:\n\n");
                for (String finding : requestFindings) {
                    sb.append("  [!] ").append(finding).append("\n");
                }
                sb.append("\n");
            }
            if (!responseFindings.isEmpty()) {
                sb.append("=== SENSITIVE DATA IN RESPONSE ===\n");
                sb.append("WARNING: The following fields may expose sensitive data:\n\n");
                for (String finding : responseFindings) {
                    sb.append("  [!] ").append(finding).append("\n");
                }
                sb.append("\n");
            }
            sb.append("--- Recommendations ---\n");
            sb.append("- Verify these fields are properly encrypted in transit (TLS)\n");
            sb.append("- Check if sensitive response fields can be masked or omitted\n");
            sb.append("- Ensure sensitive request fields are not logged server-side\n");
            sb.append("- Test for excessive data exposure (OWASP API3:2023)\n");
        }

        return sb.toString();
    }

    private void findSensitiveFields(SchemaNode schema, String prefix, List<String> findings) {
        if (schema == null) return;
        if ("object".equals(schema.getType())) {
            for (Map.Entry<String, SchemaNode> prop : schema.getProperties().entrySet()) {
                String fieldPath = prefix.isEmpty() ? prop.getKey() : prefix + "." + prop.getKey();
                if (isSensitiveFieldName(prop.getKey())) {
                    findings.add("Field: " + fieldPath + " (type: " + prop.getValue().getType() + ")");
                }
                // Recurse into nested objects/arrays
                findSensitiveFields(prop.getValue(), fieldPath, findings);
            }
        } else if ("array".equals(schema.getType()) && schema.getItems() != null) {
            findSensitiveFields(schema.getItems(), prefix + "[]", findings);
        }
    }

    private boolean isSensitiveFieldName(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase().replace("-", "_");
        return SENSITIVE_FIELD_NAMES.contains(lower);
    }

    private void clearAll() {
        requestSchemaArea.setText("");
        responseSchemaArea.setText("");
        authInfoArea.setText("");
        parametersArea.setText("");
        graphqlArea.setText("");
        curlArea.setText("");
        sensitiveDataArea.setText("");
    }
}
