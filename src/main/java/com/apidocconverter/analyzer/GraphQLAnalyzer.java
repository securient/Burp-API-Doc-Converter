package com.apidocconverter.analyzer;

import com.apidocconverter.model.EndpointData;
import com.apidocconverter.model.GraphQLOperationData;
import com.apidocconverter.model.GraphQLOperationData.OperationType;
import com.apidocconverter.model.SchemaNode;
import com.google.gson.*;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Detects GraphQL endpoints and parses GraphQL operations from HTTP traffic.
 *
 * Detection:
 * - POST requests to paths containing "graphql"
 * - POST requests with JSON body containing a "query" field with GraphQL syntax
 *
 * Parsing:
 * - Extracts operation type (query/mutation/subscription), operation name
 * - Extracts variables from the "variables" JSON field
 * - Infers response schema from the GraphQL response
 */
public class GraphQLAnalyzer {

    // Matches the operation type and name: query GetUser(...) { or mutation CreateUser { etc.
    private static final Pattern OPERATION_PATTERN = Pattern.compile(
            "^\\s*(query|mutation|subscription)\\s+([A-Za-z_]\\w*)\\s*(?:\\(|\\{)",
            Pattern.CASE_INSENSITIVE
    );

    // Matches anonymous queries that start with { directly
    private static final Pattern ANONYMOUS_QUERY_PATTERN = Pattern.compile(
            "^\\s*\\{\\s*\\w"
    );

    // Matches variable definitions like ($id: ID!, $name: String)
    private static final Pattern VARIABLE_DEF_PATTERN = Pattern.compile(
            "\\$([A-Za-z_]\\w*)\\s*:\\s*([A-Za-z_]\\w*!?(?:\\[\\w+!?\\]!?)?)"
    );

    // Common GraphQL path patterns
    private static final Set<String> GRAPHQL_PATHS = new HashSet<>(Arrays.asList(
            "/graphql", "/api/graphql", "/v1/graphql", "/v2/graphql",
            "/query", "/gql", "/api/gql"
    ));

    private final SchemaInferrer schemaInferrer;

    public GraphQLAnalyzer(SchemaInferrer schemaInferrer) {
        this.schemaInferrer = schemaInferrer;
    }

    /**
     * Determines if a request is likely a GraphQL request.
     */
    public boolean isGraphQLRequest(String path, String requestBody, String contentType) {
        if (path == null || requestBody == null) return false;

        // Check path
        String lowerPath = path.toLowerCase();
        for (String gqlPath : GRAPHQL_PATHS) {
            if (lowerPath.equals(gqlPath) || lowerPath.startsWith(gqlPath + "/")
                    || lowerPath.startsWith(gqlPath + "?")) {
                return true;
            }
        }

        // Check body for GraphQL query structure
        if (contentType != null && contentType.contains("json") && !requestBody.trim().isEmpty()) {
            try {
                JsonObject body = JsonParser.parseString(requestBody).getAsJsonObject();
                if (body.has("query")) {
                    String query = body.get("query").getAsString();
                    return looksLikeGraphQL(query);
                }
            } catch (Exception ignored) {
            }
        }

        return false;
    }

    /**
     * Checks if a string looks like a GraphQL query.
     */
    private boolean looksLikeGraphQL(String query) {
        if (query == null || query.trim().isEmpty()) return false;
        String trimmed = query.trim();
        return OPERATION_PATTERN.matcher(trimmed).find()
                || ANONYMOUS_QUERY_PATTERN.matcher(trimmed).find();
    }

    /**
     * Processes a GraphQL request/response pair and adds operation data to the endpoint.
     */
    public void processGraphQLRequest(String requestBody, String responseBody, EndpointData endpoint) {
        try {
            JsonObject body = JsonParser.parseString(requestBody).getAsJsonObject();

            if (!body.has("query")) return;

            String query = body.get("query").getAsString();
            GraphQLOperationData operation = parseOperation(query);

            if (operation == null) return;

            // Parse variables
            if (body.has("variables") && !body.get("variables").isJsonNull()) {
                JsonElement varsElement = body.get("variables");
                if (varsElement.isJsonObject()) {
                    parseVariables(varsElement.getAsJsonObject(), operation);
                }
            }

            // Also extract variable types from the query string itself
            extractVariableTypes(query, operation);

            // Parse response schema
            if (responseBody != null && !responseBody.trim().isEmpty()) {
                try {
                    JsonObject response = JsonParser.parseString(responseBody).getAsJsonObject();
                    if (response.has("data") && !response.get("data").isJsonNull()) {
                        SchemaNode responseSchema = schemaInferrer.inferFromElement(response.get("data"));
                        operation.setResponseSchema(responseSchema);
                    }
                } catch (Exception ignored) {
                }
            }

            endpoint.addGraphqlOperation(operation);

        } catch (Exception ignored) {
            // Not valid JSON or doesn't have expected structure
        }
    }

    /**
     * Parses the operation type, name from a GraphQL query string.
     */
    private GraphQLOperationData parseOperation(String query) {
        if (query == null || query.trim().isEmpty()) return null;

        String trimmed = query.trim();
        Matcher matcher = OPERATION_PATTERN.matcher(trimmed);

        if (matcher.find()) {
            String typeStr = matcher.group(1).toLowerCase();
            String name = matcher.group(2);

            OperationType type;
            switch (typeStr) {
                case "mutation":
                    type = OperationType.MUTATION;
                    break;
                case "subscription":
                    type = OperationType.SUBSCRIPTION;
                    break;
                default:
                    type = OperationType.QUERY;
                    break;
            }

            return new GraphQLOperationData(type, name, trimmed);
        }

        // Anonymous query
        if (ANONYMOUS_QUERY_PATTERN.matcher(trimmed).find()) {
            return new GraphQLOperationData(OperationType.QUERY, null, trimmed);
        }

        return null;
    }

    /**
     * Parses variable values from the JSON "variables" object and infers their schemas.
     */
    private void parseVariables(JsonObject variables, GraphQLOperationData operation) {
        for (Map.Entry<String, JsonElement> entry : variables.entrySet()) {
            String varName = entry.getKey();
            SchemaNode varSchema = schemaInferrer.inferFromElement(entry.getValue());
            operation.addVariable(varName, varSchema);
        }
    }

    /**
     * Extracts variable type annotations from the GraphQL query string itself.
     * For example: query GetUser($id: ID!, $name: String)
     */
    private void extractVariableTypes(String query, GraphQLOperationData operation) {
        Matcher matcher = VARIABLE_DEF_PATTERN.matcher(query);
        while (matcher.find()) {
            String varName = matcher.group(1);
            String graphqlType = matcher.group(2);

            // If we don't already have this variable from the JSON, create a schema
            if (!operation.getVariables().containsKey(varName)) {
                SchemaNode schema = graphqlTypeToSchema(graphqlType);
                operation.addVariable(varName, schema);
            }
        }
    }

    /**
     * Converts a GraphQL type string to a SchemaNode.
     */
    private SchemaNode graphqlTypeToSchema(String graphqlType) {
        boolean required = graphqlType.endsWith("!");
        String cleanType = graphqlType.replace("!", "");

        SchemaNode node;

        // Check for list types
        if (cleanType.startsWith("[") && cleanType.endsWith("]")) {
            node = new SchemaNode("array");
            String itemType = cleanType.substring(1, cleanType.length() - 1);
            node.setItems(graphqlTypeToSchema(itemType));
            return node;
        }

        switch (cleanType.toUpperCase()) {
            case "INT":
                node = new SchemaNode("integer");
                node.setFormat("int32");
                break;
            case "FLOAT":
                node = new SchemaNode("number");
                node.setFormat("double");
                break;
            case "BOOLEAN":
                node = new SchemaNode("boolean");
                break;
            case "ID":
                node = new SchemaNode("string");
                node.setFormat("id");
                break;
            case "STRING":
            default:
                node = new SchemaNode("string");
                break;
        }

        return node;
    }
}
