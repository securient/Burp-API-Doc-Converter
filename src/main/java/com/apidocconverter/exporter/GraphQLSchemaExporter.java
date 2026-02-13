package com.apidocconverter.exporter;

import com.apidocconverter.model.*;
import com.apidocconverter.model.GraphQLOperationData.OperationType;

import java.util.*;

/**
 * Generates a GraphQL Schema Definition Language (SDL) document
 * from observed GraphQL operations and their inferred schemas.
 */
public class GraphQLSchemaExporter {

    /**
     * Exports GraphQL SDL from captured endpoints.
     * Only processes endpoints marked as GraphQL.
     */
    public String export(List<EndpointData> endpoints) {
        List<GraphQLOperationData> queries = new ArrayList<>();
        List<GraphQLOperationData> mutations = new ArrayList<>();
        List<GraphQLOperationData> subscriptions = new ArrayList<>();
        Map<String, SchemaNode> namedTypes = new LinkedHashMap<>();
        int anonymousTypeCounter = 0;

        // Collect all GraphQL operations
        for (EndpointData ep : endpoints) {
            if (!ep.isGraphQL()) continue;
            for (GraphQLOperationData op : ep.getGraphqlOperations()) {
                switch (op.getOperationType()) {
                    case QUERY:
                        queries.add(op);
                        break;
                    case MUTATION:
                        mutations.add(op);
                        break;
                    case SUBSCRIPTION:
                        subscriptions.add(op);
                        break;
                }
            }
        }

        if (queries.isEmpty() && mutations.isEmpty() && subscriptions.isEmpty()) {
            return "# No GraphQL operations were captured.\n"
                    + "# Browse the application while recording to capture GraphQL traffic.\n";
        }

        StringBuilder sdl = new StringBuilder();
        sdl.append("# GraphQL Schema (auto-generated from captured traffic)\n");
        sdl.append("# This schema is inferred from observed operations and may be incomplete.\n\n");

        // Schema declaration
        sdl.append("schema {\n");
        if (!queries.isEmpty()) sdl.append("  query: Query\n");
        if (!mutations.isEmpty()) sdl.append("  mutation: Mutation\n");
        if (!subscriptions.isEmpty()) sdl.append("  subscription: Subscription\n");
        sdl.append("}\n\n");

        // Query type
        if (!queries.isEmpty()) {
            sdl.append("type Query {\n");
            for (GraphQLOperationData op : queries) {
                String fieldName = op.getOperationName() != null ? op.getOperationName()
                        : "anonymousQuery" + (++anonymousTypeCounter);
                sdl.append("  ").append(lcFirst(fieldName));
                appendArguments(sdl, op.getVariables());
                sdl.append(": ");

                if (op.getResponseSchema() != null) {
                    String typeName = ucFirst(fieldName) + "Response";
                    sdl.append(typeName);
                    namedTypes.put(typeName, op.getResponseSchema());
                } else {
                    sdl.append("JSON");
                }
                sdl.append("\n");
            }
            sdl.append("}\n\n");
        }

        // Mutation type
        if (!mutations.isEmpty()) {
            sdl.append("type Mutation {\n");
            for (GraphQLOperationData op : mutations) {
                String fieldName = op.getOperationName() != null ? op.getOperationName()
                        : "anonymousMutation" + (++anonymousTypeCounter);
                sdl.append("  ").append(lcFirst(fieldName));
                appendArguments(sdl, op.getVariables());
                sdl.append(": ");

                if (op.getResponseSchema() != null) {
                    String typeName = ucFirst(fieldName) + "Response";
                    sdl.append(typeName);
                    namedTypes.put(typeName, op.getResponseSchema());
                } else {
                    sdl.append("JSON");
                }
                sdl.append("\n");
            }
            sdl.append("}\n\n");
        }

        // Subscription type
        if (!subscriptions.isEmpty()) {
            sdl.append("type Subscription {\n");
            for (GraphQLOperationData op : subscriptions) {
                String fieldName = op.getOperationName() != null ? op.getOperationName()
                        : "anonymousSubscription" + (++anonymousTypeCounter);
                sdl.append("  ").append(lcFirst(fieldName));
                appendArguments(sdl, op.getVariables());
                sdl.append(": ");

                if (op.getResponseSchema() != null) {
                    String typeName = ucFirst(fieldName) + "Response";
                    sdl.append(typeName);
                    namedTypes.put(typeName, op.getResponseSchema());
                } else {
                    sdl.append("JSON");
                }
                sdl.append("\n");
            }
            sdl.append("}\n\n");
        }

        // Generate named types from response schemas
        Set<String> generated = new HashSet<>();
        Queue<Map.Entry<String, SchemaNode>> typeQueue = new LinkedList<>(namedTypes.entrySet());

        while (!typeQueue.isEmpty()) {
            Map.Entry<String, SchemaNode> entry = typeQueue.poll();
            String typeName = entry.getKey();
            SchemaNode schema = entry.getValue();

            if (generated.contains(typeName)) continue;
            generated.add(typeName);

            generateType(sdl, typeName, schema, typeQueue, anonymousTypeCounter);
            sdl.append("\n");
        }

        // Scalar for unresolved types
        sdl.append("# Scalar type for unresolved JSON responses\n");
        sdl.append("scalar JSON\n");

        return sdl.toString();
    }

    private void appendArguments(StringBuilder sdl, Map<String, SchemaNode> variables) {
        if (variables.isEmpty()) return;

        sdl.append("(");
        boolean first = true;
        for (Map.Entry<String, SchemaNode> var : variables.entrySet()) {
            if (!first) sdl.append(", ");
            sdl.append(var.getKey()).append(": ").append(schemaToGraphQLType(var.getValue()));
            first = false;
        }
        sdl.append(")");
    }

    private void generateType(StringBuilder sdl, String typeName, SchemaNode schema,
                               Queue<Map.Entry<String, SchemaNode>> typeQueue, int counter) {
        if (schema == null || !"object".equals(schema.getType())) {
            // Non-object type, skip
            return;
        }

        sdl.append("type ").append(typeName).append(" {\n");

        for (Map.Entry<String, SchemaNode> prop : schema.getProperties().entrySet()) {
            String fieldName = prop.getKey();
            SchemaNode fieldSchema = prop.getValue();

            sdl.append("  ").append(fieldName).append(": ");

            if ("object".equals(fieldSchema.getType()) && !fieldSchema.getProperties().isEmpty()) {
                // Nested object -> create a named type
                String nestedTypeName = typeName + ucFirst(fieldName);
                sdl.append(nestedTypeName);
                typeQueue.add(new AbstractMap.SimpleEntry<>(nestedTypeName, fieldSchema));
            } else if ("array".equals(fieldSchema.getType())) {
                sdl.append("[");
                if (fieldSchema.getItems() != null && "object".equals(fieldSchema.getItems().getType())) {
                    String itemTypeName = typeName + ucFirst(fieldName) + "Item";
                    sdl.append(itemTypeName);
                    typeQueue.add(new AbstractMap.SimpleEntry<>(itemTypeName, fieldSchema.getItems()));
                } else {
                    sdl.append(schemaToGraphQLType(fieldSchema.getItems()));
                }
                sdl.append("]");
            } else {
                sdl.append(schemaToGraphQLType(fieldSchema));
            }

            sdl.append("\n");
        }

        sdl.append("}\n");
    }

    /**
     * Converts a SchemaNode type to a GraphQL scalar type.
     */
    private String schemaToGraphQLType(SchemaNode schema) {
        if (schema == null) return "JSON";

        String type = schema.getType();
        if (type == null) return "JSON";

        switch (type) {
            case "string":
                if ("id".equals(schema.getFormat())) return "ID";
                return "String";
            case "integer":
                return "Int";
            case "number":
                return "Float";
            case "boolean":
                return "Boolean";
            case "object":
                return "JSON";
            case "array":
                if (schema.getItems() != null) {
                    return "[" + schemaToGraphQLType(schema.getItems()) + "]";
                }
                return "[JSON]";
            default:
                return "String";
        }
    }

    private String ucFirst(String s) {
        if (s == null || s.isEmpty()) return s;
        return s.substring(0, 1).toUpperCase() + s.substring(1);
    }

    private String lcFirst(String s) {
        if (s == null || s.isEmpty()) return s;
        return s.substring(0, 1).toLowerCase() + s.substring(1);
    }
}
