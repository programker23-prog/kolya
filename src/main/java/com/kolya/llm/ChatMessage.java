package com.kolya.llm;

import java.util.Collections;
import java.util.List;

public class ChatMessage {

    public enum Role {
        SYSTEM, USER, ASSISTANT, TOOL
    }

    private final Role role;
    private final String content;
    private final List<ToolCallRequest> toolCalls;
    private final String toolCallId;

    private ChatMessage(Role role, String content, List<ToolCallRequest> toolCalls, String toolCallId) {
        this.role = role;
        this.content = content;
        this.toolCalls = toolCalls;
        this.toolCallId = toolCallId;
    }

    public static ChatMessage system(String content) {
        return new ChatMessage(Role.SYSTEM, content, Collections.emptyList(), null);
    }

    public static ChatMessage user(String content) {
        return new ChatMessage(Role.USER, content, Collections.emptyList(), null);
    }

    public static ChatMessage assistantText(String content) {
        return new ChatMessage(Role.ASSISTANT, content, Collections.emptyList(), null);
    }

    public static ChatMessage assistantToolCalls(List<ToolCallRequest> toolCalls) {
        return new ChatMessage(Role.ASSISTANT, null, toolCalls, null);
    }

    public static ChatMessage toolResult(String toolCallId, String content) {
        return new ChatMessage(Role.TOOL, content, Collections.emptyList(), toolCallId);
    }

    public Role getRole() {
        return role;
    }

    public String getContent() {
        return content;
    }

    public List<ToolCallRequest> getToolCalls() {
        return toolCalls;
    }

    public String getToolCallId() {
        return toolCallId;
    }
}
