package com.apidocconverter.model;

import java.util.*;

/**
 * Represents a single observed GraphQL operation (query, mutation, or subscription).
 */
public class GraphQLOperationData {

    public enum OperationType {
        QUERY("Query"),
        MUTATION("Mutation"),
        SUBSCRIPTION("Subscription");

        private final String displayName;

        OperationType(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    private final OperationType operationType;
    private final String operationName;
    private final String rawQuery;
    private final Map<String, SchemaNode> variables; // variable name -> inferred schema
    private SchemaNode responseSchema;
    private int hitCount;

    public GraphQLOperationData(OperationType operationType, String operationName, String rawQuery) {
        this.operationType = operationType;
        this.operationName = operationName;
        this.rawQuery = rawQuery;
        this.variables = new LinkedHashMap<>();
        this.hitCount = 1;
    }

    public OperationType getOperationType() {
        return operationType;
    }

    public String getOperationName() {
        return operationName;
    }

    public String getRawQuery() {
        return rawQuery;
    }

    public Map<String, SchemaNode> getVariables() {
        return variables;
    }

    public void addVariable(String name, SchemaNode schema) {
        variables.put(name, schema);
    }

    public SchemaNode getResponseSchema() {
        return responseSchema;
    }

    public void setResponseSchema(SchemaNode responseSchema) {
        this.responseSchema = responseSchema;
    }

    public int getHitCount() {
        return hitCount;
    }

    public void incrementHitCount() {
        this.hitCount++;
    }

    /**
     * Key for deduplicating operations: type + name.
     */
    public String getKey() {
        return operationType.name() + ":" + (operationName != null ? operationName : "_anonymous_");
    }
}
