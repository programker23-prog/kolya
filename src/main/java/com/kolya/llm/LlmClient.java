package com.kolya.llm;

import java.util.List;

public interface LlmClient {

    ChatResult chat(List<ChatMessage> messages, List<ToolSpec> tools) throws LlmException;
}
