package com.kolya.agent;

import com.kolya.llm.ChatMessage;
import com.kolya.llm.ChatResult;
import com.kolya.llm.LlmException;
import com.kolya.llm.MockLlmClient;
import com.kolya.llm.ToolCallRequest;
import com.kolya.store.Reminder;
import com.kolya.store.ReminderStore;
import com.kolya.tools.AddReminderTool;
import com.kolya.tools.ToolRegistry;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class AgentLoopTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private ReminderStore reminderStore;
    private ToolRegistry registry;

    @Before
    public void setUp() throws Exception {
        reminderStore = new ReminderStore(tempFolder.newFile("reminders.json"));
        registry = new ToolRegistry();
        registry.register(new AddReminderTool(reminderStore));
    }

    @Test
    public void singleToolCallThenFinalReply() throws Exception {
        MockLlmClient llm = new MockLlmClient();
        llm.thenReturn(ChatResult.toolCalls(Collections.singletonList(
                new ToolCallRequest("call-1", "add_reminder",
                        "{\"text\":\"call Ivan\",\"dueIso\":\"2026-08-14T10:00:00Z\"}"))));
        llm.thenReturn(ChatResult.finalContent("Okay, I've set that reminder."));

        AgentLoop loop = new AgentLoop(llm, registry, 6);
        List<ChatMessage> messages = Collections.singletonList(
                ChatMessage.user("Remind me tomorrow at 10 to call Ivan"));

        AgentResult result = loop.run(messages);

        assertTrue(result.isReply());
        assertEquals("Okay, I've set that reminder.", result.getText());
        List<Reminder> reminders = reminderStore.list();
        assertEquals(1, reminders.size());
        assertEquals("call Ivan", reminders.get(0).getText());
        assertEquals(2, llm.getCallCount());
    }

    @Test
    public void malformedToolCallsProduceErrorMessagesAndLoopContinues() throws Exception {
        MockLlmClient llm = new MockLlmClient();
        llm.thenReturn(ChatResult.toolCalls(Arrays.asList(
                new ToolCallRequest("call-1", "add_reminder", "{not valid json"),
                new ToolCallRequest("call-2", "no_such_tool", "{}"),
                new ToolCallRequest("call-3", "add_reminder", "{}"))));
        llm.thenReturn(ChatResult.finalContent("Sorry, something went wrong with that request."));

        AgentLoop loop = new AgentLoop(llm, registry, 6);
        AgentResult result = loop.run(Collections.singletonList(ChatMessage.user("garbled request")));

        assertTrue(result.isReply());
        assertEquals("Sorry, something went wrong with that request.", result.getText());
        assertEquals(2, llm.getCallCount());

        List<ChatMessage> secondCallMessages = llm.getMessagesReceivedOnCall(2);
        List<ChatMessage> toolMessages = secondCallMessages.stream()
                .filter(m -> m.getRole() == ChatMessage.Role.TOOL)
                .collect(java.util.stream.Collectors.toList());
        assertEquals(3, toolMessages.size());
        assertTrue(toolMessages.get(0).getContent().contains("invalid_arguments_json"));
        assertTrue(toolMessages.get(1).getContent().contains("unknown_tool"));
        assertTrue(toolMessages.get(2).getContent().contains("tool_execution_failed"));
    }

    @Test
    public void maxStepsGuardStopsAnInfiniteToolCallLoop() {
        MockLlmClient llm = new MockLlmClient();
        llm.alwaysReturn(ChatResult.toolCalls(Collections.singletonList(
                new ToolCallRequest("call-x", "add_reminder", "{}"))));

        AgentLoop loop = new AgentLoop(llm, registry, 3);
        AgentResult result = loop.run(Collections.singletonList(ChatMessage.user("never finalize")));

        assertTrue(result.isSkip());
        assertEquals("max_steps_reached", result.getText());
        assertEquals(3, llm.getCallCount());
    }

    @Test
    public void llmFailureIsSkippedGracefully() {
        MockLlmClient llm = new MockLlmClient();
        llm.thenThrow(new LlmException("simulated timeout"));

        AgentLoop loop = new AgentLoop(llm, registry, 6);
        AgentResult result = loop.run(Collections.singletonList(ChatMessage.user("hello")));

        assertTrue(result.isSkip());
        assertEquals("llm_failed", result.getText());
        assertEquals(1, llm.getCallCount());
    }
}
