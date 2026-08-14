package com.kolya.llm;

public class ToolCallRequest {

    private final String id;
    private final String name;
    private final String argumentsJson;

    public ToolCallRequest(String id, String name, String argumentsJson) {
        this.id = id;
        this.name = name;
        this.argumentsJson = argumentsJson;
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getArgumentsJson() {
        return argumentsJson;
    }
}
