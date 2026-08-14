package com.kolya.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/** LlmClient backed by an OpenAI-compatible /chat/completions HTTP endpoint. */
public class OkHttpLlmClient implements LlmClient {

    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");

    private final String endpoint;
    private final String model;
    private final String apiKey;
    private final OkHttpClient httpClient;
    private final ObjectMapper mapper = new ObjectMapper();

    public OkHttpLlmClient(String endpoint, String model, String apiKey, int timeoutMs) {
        this.endpoint = endpoint;
        this.model = model;
        this.apiKey = apiKey;
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .writeTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .build();
    }

    @Override
    public ChatResult chat(List<ChatMessage> messages, List<ToolSpec> tools) throws LlmException {
        String requestJson = buildRequestJson(messages, tools);
        Request request = new Request.Builder()
                .url(endpoint)
                .header("Authorization", "Bearer " + apiKey)
                .post(RequestBody.create(requestJson, JSON))
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                throw new LlmException("LLM request failed with status " + response.code());
            }
            ResponseBody responseBody = response.body();
            if (responseBody == null) {
                throw new LlmException("LLM response had no body");
            }
            return parseResponseJson(responseBody.string());
        } catch (IOException e) {
            throw new LlmException("LLM request failed: " + e.getMessage(), e);
        }
    }

    String buildRequestJson(List<ChatMessage> messages, List<ToolSpec> tools) throws LlmException {
        try {
            ObjectNode root = mapper.createObjectNode();
            root.put("model", model);
            ArrayNode jsonMessages = root.putArray("messages");
            for (ChatMessage message : messages) {
                jsonMessages.add(toJsonMessage(message));
            }
            if (tools != null && !tools.isEmpty()) {
                ArrayNode jsonTools = root.putArray("tools");
                for (ToolSpec spec : tools) {
                    jsonTools.add(toJsonTool(spec));
                }
            }
            return mapper.writeValueAsString(root);
        } catch (Exception e) {
            throw new LlmException("failed to build LLM request", e);
        }
    }

    private ObjectNode toJsonMessage(ChatMessage message) {
        ObjectNode node = mapper.createObjectNode();
        node.put("role", message.getRole().name().toLowerCase(Locale.ROOT));

        if (message.getRole() == ChatMessage.Role.ASSISTANT && !message.getToolCalls().isEmpty()) {
            node.putNull("content");
            ArrayNode toolCalls = node.putArray("tool_calls");
            for (ToolCallRequest call : message.getToolCalls()) {
                ObjectNode callNode = toolCalls.addObject();
                callNode.put("id", call.getId());
                callNode.put("type", "function");
                ObjectNode function = callNode.putObject("function");
                function.put("name", call.getName());
                function.put("arguments", call.getArgumentsJson());
            }
        } else {
            node.put("content", message.getContent());
        }

        if (message.getRole() == ChatMessage.Role.TOOL) {
            node.put("tool_call_id", message.getToolCallId());
        }
        return node;
    }

    private ObjectNode toJsonTool(ToolSpec spec) {
        ObjectNode node = mapper.createObjectNode();
        node.put("type", "function");
        ObjectNode function = node.putObject("function");
        function.put("name", spec.getName());
        function.put("description", spec.getDescription());
        function.set("parameters", spec.getParametersSchema());
        return node;
    }

    ChatResult parseResponseJson(String body) throws LlmException {
        try {
            JsonNode root = mapper.readTree(body);
            JsonNode choices = root.get("choices");
            if (choices == null || !choices.isArray() || choices.size() == 0) {
                throw new LlmException("LLM response missing choices");
            }
            JsonNode message = choices.get(0).get("message");
            if (message == null) {
                throw new LlmException("LLM response missing message");
            }

            JsonNode toolCallsNode = message.get("tool_calls");
            if (toolCallsNode != null && toolCallsNode.isArray() && toolCallsNode.size() > 0) {
                List<ToolCallRequest> calls = new ArrayList<>();
                for (JsonNode callNode : toolCallsNode) {
                    String id = callNode.path("id").asText();
                    JsonNode function = callNode.path("function");
                    String name = function.path("name").asText();
                    String arguments = function.path("arguments").asText("{}");
                    calls.add(new ToolCallRequest(id, name, arguments));
                }
                return ChatResult.toolCalls(calls);
            }

            JsonNode contentNode = message.get("content");
            if (contentNode == null || contentNode.isNull()) {
                throw new LlmException("LLM response has neither content nor tool_calls");
            }
            return ChatResult.finalContent(contentNode.asText());
        } catch (LlmException e) {
            throw e;
        } catch (Exception e) {
            throw new LlmException("failed to parse LLM response", e);
        }
    }
}
