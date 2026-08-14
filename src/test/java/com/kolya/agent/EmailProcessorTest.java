package com.kolya.agent;

import com.kolya.llm.ChatResult;
import com.kolya.llm.MockLlmClient;
import com.kolya.llm.ToolCallRequest;
import com.kolya.mail.MockMailChannel;
import com.kolya.mail.Msg;
import com.kolya.store.ReminderStore;
import com.kolya.store.SeenStore;
import com.kolya.tools.AddReminderTool;
import com.kolya.tools.CurrentDateTimeTool;
import com.kolya.tools.FindItemsTool;
import com.kolya.tools.ToolRegistry;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class EmailProcessorTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private ReminderStore reminderStore;
    private ToolRegistry registry;
    private SeenStore seenStore;
    private MockMailChannel mailChannel;

    @Before
    public void setUp() throws Exception {
        reminderStore = new ReminderStore(new File(tempFolder.getRoot(), "reminders.json"));
        registry = new ToolRegistry();
        registry.register(new AddReminderTool(reminderStore));
        registry.register(new FindItemsTool(reminderStore));
        registry.register(new CurrentDateTimeTool(Clock.fixed(Instant.parse("2026-08-14T09:00:00Z"), ZoneOffset.UTC)));
        seenStore = new SeenStore(new File(tempFolder.getRoot(), "seen.txt"));
        mailChannel = new MockMailChannel();
    }

    @Test
    public void pollOnceRepliesAndMarksSeen_secondPollSkipsAlreadySeen() throws Exception {
        Msg msg1 = new Msg("entry-1", "msg-1", "ivan@example.com", "hi", "remind me to call Ivan", "2026-08-14T09:00:00Z");
        Msg msg2 = new Msg("entry-2", "msg-2", "olga@example.com", "hi", "hello there", "2026-08-14T09:01:00Z");
        mailChannel.seedUnread(msg1);
        mailChannel.seedUnread(msg2);

        MockLlmClient llm = new MockLlmClient();
        llm.thenReturn(ChatResult.toolCalls(Collections.singletonList(
                new ToolCallRequest("call-1", "add_reminder",
                        "{\"text\":\"call Ivan\",\"dueIso\":\"2026-08-14T10:00:00Z\"}"))));
        llm.thenReturn(ChatResult.finalContent("Reminder set for calling Ivan."));
        llm.thenReturn(ChatResult.finalContent("Hello back!"));

        EmailProcessor processor = new EmailProcessor(mailChannel, seenStore, new AgentLoop(llm, registry, 6));

        int processedFirstPoll = processor.pollOnce();

        assertEquals(2, processedFirstPoll);
        assertEquals(2, mailChannel.getSentReplies().size());
        assertTrue(seenStore.contains("entry-1"));
        assertTrue(seenStore.contains("entry-2"));
        assertEquals(3, llm.getCallCount());

        int processedSecondPoll = processor.pollOnce();

        assertEquals(0, processedSecondPoll);
        assertEquals(2, mailChannel.getSentReplies().size());
        assertEquals(3, llm.getCallCount());
    }

    @Test
    public void goldenExample_remindMeToCallIvan() throws Exception {
        Msg msg = new Msg("entry-1", "msg-1", "ivan@example.com", "reminder", "Remind me tomorrow at 10 to call Ivan", "2026-08-14T09:00:00Z");
        mailChannel.seedUnread(msg);

        MockLlmClient llm = new MockLlmClient();
        llm.thenReturn(ChatResult.toolCalls(Collections.singletonList(
                new ToolCallRequest("call-1", "add_reminder",
                        "{\"text\":\"call Ivan\",\"dueIso\":\"2026-08-15T10:00:00Z\"}"))));
        llm.thenReturn(ChatResult.finalContent("Done -- I've set a reminder for tomorrow at 10 to call Ivan."));

        EmailProcessor processor = new EmailProcessor(mailChannel, seenStore, new AgentLoop(llm, registry, 6));
        processor.pollOnce();

        assertEquals(1, mailChannel.getSentReplies().size());
        assertTrue(mailChannel.getSentReplies().get(0).getReplyText().contains("reminder"));
        assertEquals(1, reminderStore.list().size());
    }

    @Test
    public void goldenExample_whatsPlanned() throws Exception {
        reminderStore.add("call Ivan", "2026-08-15T10:00:00Z");
        Msg msg = new Msg("entry-1", "msg-1", "ivan@example.com", "planning", "What's planned?", "2026-08-14T09:00:00Z");
        mailChannel.seedUnread(msg);

        MockLlmClient llm = new MockLlmClient();
        llm.thenReturn(ChatResult.toolCalls(Collections.singletonList(
                new ToolCallRequest("call-1", "find_items", "{\"query\":\"\"}"))));
        llm.thenReturn(ChatResult.finalContent("You have one thing planned: call Ivan."));

        EmailProcessor processor = new EmailProcessor(mailChannel, seenStore, new AgentLoop(llm, registry, 6));
        processor.pollOnce();

        assertEquals(1, mailChannel.getSentReplies().size());
        assertTrue(mailChannel.getSentReplies().get(0).getReplyText().contains("call Ivan"));
    }

    @Test
    public void goldenExample_todaysDate() throws Exception {
        Msg msg = new Msg("entry-1", "msg-1", "ivan@example.com", "date", "Today's date?", "2026-08-14T09:00:00Z");
        mailChannel.seedUnread(msg);

        MockLlmClient llm = new MockLlmClient();
        llm.thenReturn(ChatResult.toolCalls(Collections.singletonList(
                new ToolCallRequest("call-1", "current_datetime", "{}"))));
        llm.thenReturn(ChatResult.finalContent("Today is 2026-08-14."));

        EmailProcessor processor = new EmailProcessor(mailChannel, seenStore, new AgentLoop(llm, registry, 6));
        processor.pollOnce();

        assertEquals(1, mailChannel.getSentReplies().size());
        assertTrue(mailChannel.getSentReplies().get(0).getReplyText().contains("2026-08-14"));
    }

    @Test
    public void goldenExample_emptyOrJunkBody_gracefulNoCrashNoToolCall() throws Exception {
        Msg msg = new Msg("entry-1", "msg-1", "spam@example.com", "", "", "2026-08-14T09:00:00Z");
        mailChannel.seedUnread(msg);

        MockLlmClient llm = new MockLlmClient();
        llm.thenReturn(ChatResult.finalContent("Thanks for your email."));

        EmailProcessor processor = new EmailProcessor(mailChannel, seenStore, new AgentLoop(llm, registry, 6));
        int processed = processor.pollOnce();

        assertEquals(1, processed);
        assertEquals(1, mailChannel.getSentReplies().size());
        assertEquals(1, llm.getCallCount());
        assertTrue(seenStore.contains("entry-1"));
    }
}
