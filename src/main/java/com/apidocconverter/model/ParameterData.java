package com.apidocconverter.model;

/**
 * Represents a single parameter (query, header, path, or cookie) with inferred type info.
 */
public class ParameterData {

    public enum ParameterLocation {
        QUERY("query"),
        HEADER("header"),
        PATH("path"),
        COOKIE("cookie");

        private final String openApiName;

        ParameterLocation(String openApiName) {
            this.openApiName = openApiName;
        }

        public String getOpenApiName() {
            return openApiName;
        }
    }

    private final String name;
    private final ParameterLocation location;
    private SchemaNode schema;
    private boolean required;
    private Object example;
    private int observationCount;

    public ParameterData(String name, ParameterLocation location) {
        this.name = name;
        this.location = location;
        this.schema = new SchemaNode("string");
        this.required = false;
        this.observationCount = 0;
    }

    public String getName() {
        return name;
    }

    public ParameterLocation getLocation() {
        return location;
    }

    public SchemaNode getSchema() {
        return schema;
    }

    public void setSchema(SchemaNode schema) {
        this.schema = schema;
    }

    public boolean isRequired() {
        return required;
    }

    public void setRequired(boolean required) {
        this.required = required;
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

    public void incrementObservationCount() {
        this.observationCount++;
    }

    public void setObservationCount(int count) {
        this.observationCount = count;
    }
}
