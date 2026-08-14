package com.kolya.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class OkHttpLlmClientTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private OkHttpLlmClient client() {
        return new OkHttpLlmClient("https://api.openai.com/v1/chat/completions", "gpt-4o-mini", "sk-test", 15000);
    }

    @Test
    public void buildsRequestBodyWithMessagesAndTools() throws Exception {
        List<ChatMessage> messages = Arrays.asList(
                ChatMessage.system("be helpful"),
                ChatMessage.user("hello"),
                ChatMessage.toolResult("call-1", "{\"ok\":true}"));
        ObjectNode paramsSchema = mapper.createObjectNode();
        paramsSchema.put("type", "object");
        List<ToolSpec> tools = Collections.singletonList(
                new ToolSpec("current_datetime", "returns now", paramsSchema));

        String requestJson = client().buildRequestJson(messages, tools);
        JsonNode root = mapper.readTree(requestJson);

        assertEquals("gpt-4o-mini", root.get("model").asText());
        JsonNode jsonMessages = root.get("messages");
        assertEquals(3, jsonMessages.size());
        assertEquals("system", jsonMessages.get(0).get("role").asText());
        assertEquals("user", jsonMessages.get(1).get("role").asText());
        assertEquals("tool", jsonMessages.get(2).get("role").asText());
        assertEquals("call-1", jsonMessages.get(2).get("tool_call_id").asText());

        JsonNode jsonTools = root.get("tools");
        assertEquals(1, jsonTools.size());
        assertEquals("function", jsonTools.get(0).get("type").asText());
        assertEquals("current_datetime", jsonTools.get(0).get("function").get("name").asText());
    }

    @Test
    public void parsesFinalContentResponse() throws Exception {
        String body = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"hi there\"}}]}";

        ChatResult result = client().parseResponseJson(body);

        assertTrue(result.hasFinalContent());
        assertEquals("hi there", result.getFinalContent());
    }

    @Test
    public void parsesToolCallsResponse() throws Exception {
        String body = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":null,"
                + "\"tool_calls\":[{\"id\":\"call-1\",\"type\":\"function\",\"function\":"
                + "{\"name\":\"current_datetime\",\"arguments\":\"{}\"}}]}}]}";

        ChatResult result = client().parseResponseJson(body);

        assertNull(result.getFinalContent());
        assertEquals(1, result.getToolCalls().size());
        assertEquals("call-1", result.getToolCalls().get(0).getId());
        assertEquals("current_datetime", result.getToolCalls().get(0).getName());
        assertEquals("{}", result.getToolCalls().get(0).getArgumentsJson());
    }

    @Test(expected = LlmException.class)
    public void malformedResponseThrowsLlmException() throws Exception {
        client().parseResponseJson("{\"unexpected\":true}");
    }
}
