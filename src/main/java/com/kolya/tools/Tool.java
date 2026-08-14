package com.kolya.tools;

import com.fasterxml.jackson.databind.JsonNode;

public interface Tool {

    String name();

    String description();

    JsonNode parametersSchema();

    ToolResult execute(JsonNode arguments) throws ToolExecutionException;
}
