package com.kolya.agent;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kolya.llm.ChatMessage;
import com.kolya.llm.ChatResult;
import com.kolya.llm.LlmClient;
import com.kolya.llm.LlmException;
import com.kolya.llm.ToolCallRequest;
import com.kolya.tools.Tool;
import com.kolya.tools.ToolExecutionException;
import com.kolya.tools.ToolRegistry;
import com.kolya.tools.ToolResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class AgentLoop {

    private static final Logger log = LoggerFactory.getLogger(AgentLoop.class);

    private final LlmClient llmClient;
    private final ToolRegistry registry;
    private final int maxSteps;
    private final ObjectMapper mapper = new ObjectMapper();

    public AgentLoop(LlmClient llmClient, ToolRegistry registry, int maxSteps) {
        this.llmClient = llmClient;
        this.registry = registry;
        this.maxSteps = maxSteps;
    }

    public AgentResult run(List<ChatMessage> initialMessages) {
        List<ChatMessage> messages = new ArrayList<>(initialMessages);

        for (int step = 1; step <= maxSteps; step++) {
            ChatResult result;
            try {
                result = llmClient.chat(messages, registry.toToolSpecs());
            } catch (LlmException e) {
                log.warn("event=llm_failed reason={}", e.getMessage());
                return AgentResult.skip("llm_failed");
            }

            if (result.hasFinalContent()) {
                return AgentResult.reply(result.getFinalContent());
            }

            messages.add(ChatMessage.assistantToolCalls(result.getToolCalls()));

            for (ToolCallRequest call : result.getToolCalls()) {
                messages.add(executeToolCall(call));
            }
        }

        log.warn("event=agent_max_steps_reached");
        return AgentResult.skip("max_steps_reached");
    }

    private ChatMessage executeToolCall(ToolCallRequest call) {
        JsonNode args;
        try {
            args = mapper.readTree(call.getArgumentsJson());
        } catch (JsonProcessingException e) {
            log.warn("event=agent_tool_call tool={} status=parse_error", call.getName());
            return ChatMessage.toolResult(call.getId(), errorJson("invalid_arguments_json"));
        }

        Optional<Tool> tool = registry.find(call.getName());
        if (!tool.isPresent()) {
            log.warn("event=agent_tool_call tool={} status=unknown_tool", call.getName());
            return ChatMessage.toolResult(call.getId(), errorJson("unknown_tool"));
        }

        try {
            ToolResult toolResult = tool.get().execute(args);
            log.info("event=agent_tool_call tool={} status=ok", call.getName());
            return ChatMessage.toolResult(call.getId(), toolResult.getContent());
        } catch (ToolExecutionException | RuntimeException e) {
            log.warn("event=agent_tool_call tool={} status=execution_error reason={}",
                    call.getName(), e.getMessage());
            return ChatMessage.toolResult(call.getId(), errorJson("tool_execution_failed"));
        }
    }

    private String errorJson(String error) {
        ObjectNode node = mapper.createObjectNode();
        node.put("error", error);
        return node.toString();
    }
}
