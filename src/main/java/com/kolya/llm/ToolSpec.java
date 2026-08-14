package com.kolya.llm;

import com.fasterxml.jackson.databind.JsonNode;

public class ToolSpec {

    private final String name;
    private final String description;
    private final JsonNode parametersSchema;

    public ToolSpec(String name, String description, JsonNode parametersSchema) {
        this.name = name;
        this.description = description;
        this.parametersSchema = parametersSchema;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public JsonNode getParametersSchema() {
        return parametersSchema;
    }
}
