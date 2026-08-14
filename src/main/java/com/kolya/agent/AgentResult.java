package com.kolya.agent;

public class AgentResult {

    public enum Type {
        REPLY, SKIP
    }

    private final Type type;
    private final String text;

    private AgentResult(Type type, String text) {
        this.type = type;
        this.text = text;
    }

    public static AgentResult reply(String text) {
        return new AgentResult(Type.REPLY, text);
    }

    public static AgentResult skip(String reason) {
        return new AgentResult(Type.SKIP, reason);
    }

    public boolean isReply() {
        return type == Type.REPLY;
    }

    public boolean isSkip() {
        return type == Type.SKIP;
    }

    public String getText() {
        return text;
    }
}
