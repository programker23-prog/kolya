package com.kolya.tools;

public class ToolResult {

    private final boolean success;
    private final String content;

    private ToolResult(boolean success, String content) {
        this.success = success;
        this.content = content;
    }

    public static ToolResult success(String jsonContent) {
        return new ToolResult(true, jsonContent);
    }

    public static ToolResult failure(String jsonContent) {
        return new ToolResult(false, jsonContent);
    }

    public boolean isSuccess() {
        return success;
    }

    public String getContent() {
        return content;
    }
}
