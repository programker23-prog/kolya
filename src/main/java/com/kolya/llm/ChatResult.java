package com.kolya.llm;

import java.util.Collections;
import java.util.List;

public class ChatResult {

    private final String finalContent;
    private final List<ToolCallRequest> toolCalls;

    private ChatResult(String finalContent, List<ToolCallRequest> toolCalls) {
        this.finalContent = finalContent;
        this.toolCalls = toolCalls;
    }

    public static ChatResult finalContent(String content) {
        return new ChatResult(content, Collections.emptyList());
    }

    public static ChatResult toolCalls(List<ToolCallRequest> toolCalls) {
        return new ChatResult(null, toolCalls);
    }

    public boolean hasFinalContent() {
        return finalContent != null;
    }

    public String getFinalContent() {
        return finalContent;
    }

    public List<ToolCallRequest> getToolCalls() {
        return toolCalls;
    }
}
