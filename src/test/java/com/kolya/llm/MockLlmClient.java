package com.kolya.llm;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** Test-only scripted LlmClient: queue up responses (or exceptions) to return in order. */
public class MockLlmClient implements LlmClient {

    private final Deque<ScriptedResponse> queue = new ArrayDeque<>();
    private final List<List<ChatMessage>> receivedMessages = new ArrayList<>();
    private ChatResult repeatingDefault;
    private int callCount = 0;

    public MockLlmClient thenReturn(ChatResult result) {
        queue.add(new ScriptedResponse(result, null));
        return this;
    }

    public MockLlmClient thenThrow(LlmException exception) {
        queue.add(new ScriptedResponse(null, exception));
        return this;
    }

    public MockLlmClient alwaysReturn(ChatResult result) {
        this.repeatingDefault = result;
        return this;
    }

    @Override
    public ChatResult chat(List<ChatMessage> messages, List<ToolSpec> tools) throws LlmException {
        callCount++;
        receivedMessages.add(new ArrayList<>(messages));
        ScriptedResponse next = queue.poll();
        if (next != null) {
            if (next.exception != null) {
                throw next.exception;
            }
            return next.result;
        }
        if (repeatingDefault != null) {
            return repeatingDefault;
        }
        throw new IllegalStateException("MockLlmClient script exhausted after " + callCount + " calls");
    }

    public int getCallCount() {
        return callCount;
    }

    public List<ChatMessage> getMessagesReceivedOnCall(int oneBasedCallIndex) {
        return receivedMessages.get(oneBasedCallIndex - 1);
    }

    private static class ScriptedResponse {
        final ChatResult result;
        final LlmException exception;

        ScriptedResponse(ChatResult result, LlmException exception) {
            this.result = result;
            this.exception = exception;
        }
    }
}
