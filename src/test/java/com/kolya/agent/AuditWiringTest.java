package com.kolya.agent;

import com.kolya.audit.AuditLogger;
import com.kolya.llm.ChatMessage;
import com.kolya.llm.ChatResult;
import com.kolya.llm.LlmException;
import com.kolya.llm.MockLlmClient;
import com.kolya.llm.ToolCallRequest;
import com.kolya.mail.MockMailChannel;
import com.kolya.mail.Msg;
import com.kolya.store.ReminderStore;
import com.kolya.store.SeenStore;
import com.kolya.tools.AddReminderTool;
import com.kolya.tools.ToolRegistry;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Clock;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AuditWiringTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private byte[] key;
    private ToolRegistry registry;
    private ReminderStore reminderStore;

    @Before
    public void setUp() throws Exception {
        key = "test-key".getBytes(StandardCharsets.UTF_8);
        reminderStore = new ReminderStore(new File(tempFolder.getRoot(), "reminders.json"));
        registry = new ToolRegistry();
        registry.register(new AddReminderTool(reminderStore));
    }

    private long countLinesContaining(File file, String substring) throws Exception {
        return Files.readAllLines(file.toPath(), StandardCharsets.UTF_8).stream()
                .filter(line -> line.contains(substring))
                .count();
    }

    @Test
    public void agentLoopAuditsToolCallsAndNeverStoresRawArguments() throws Exception {
        File auditFile = new File(tempFolder.getRoot(), "audit.jsonl");
        AuditLogger auditLogger = new AuditLogger(auditFile, key, Clock.systemUTC());

        MockLlmClient llm = new MockLlmClient();
        llm.thenReturn(ChatResult.toolCalls(Collections.singletonList(
                new ToolCallRequest("call-1", "add_reminder",
                        "{\"text\":\"a very secret reminder\",\"dueIso\":\"2026-08-14T10:00:00Z\"}"))));
        llm.thenReturn(ChatResult.finalContent("done"));

        AgentLoop loop = new AgentLoop(llm, registry, 6, auditLogger);
        loop.run(Collections.singletonList(ChatMessage.user("hi")), "entry-1");

        assertTrue(auditLogger.verifyChain());
        assertEquals(1, countLinesContaining(auditFile, "\"event\":\"agent_tool_call\""));
        assertEquals(1, countLinesContaining(auditFile, "\"tool\":\"add_reminder\""));
        assertEquals(0, countLinesContaining(auditFile, "a very secret reminder"));
    }

    @Test
    public void agentLoopAuditsLlmFailure() throws Exception {
        File auditFile = new File(tempFolder.getRoot(), "audit.jsonl");
        AuditLogger auditLogger = new AuditLogger(auditFile, key, Clock.systemUTC());

        MockLlmClient llm = new MockLlmClient();
        llm.thenThrow(new LlmException("simulated timeout"));

        AgentLoop loop = new AgentLoop(llm, registry, 6, auditLogger);
        loop.run(Collections.singletonList(ChatMessage.user("hi")), "entry-1");

        assertEquals(1, countLinesContaining(auditFile, "\"event\":\"llm_failed\""));
    }

    @Test
    public void emailProcessorAuditsOneAgentMailSeenPerProcessedEmail() throws Exception {
        File auditFile = new File(tempFolder.getRoot(), "audit.jsonl");
        AuditLogger auditLogger = new AuditLogger(auditFile, key, Clock.systemUTC());
        SeenStore seenStore = new SeenStore(new File(tempFolder.getRoot(), "seen.txt"));
        MockMailChannel mailChannel = new MockMailChannel();
        mailChannel.seedUnread(new Msg("entry-1", "msg-1", "a@example.com", "hi", "hello", "2026-08-14T09:00:00Z"));
        mailChannel.seedUnread(new Msg("entry-2", "msg-2", "b@example.com", "hi", "hello again", "2026-08-14T09:01:00Z"));

        MockLlmClient llm = new MockLlmClient();
        llm.thenReturn(ChatResult.finalContent("reply 1"));
        llm.thenReturn(ChatResult.finalContent("reply 2"));

        AgentLoop agentLoop = new AgentLoop(llm, registry, 6, auditLogger);
        EmailProcessor processor = new EmailProcessor(mailChannel, seenStore, agentLoop, auditLogger);
        processor.pollOnce();

        assertEquals(2, countLinesContaining(auditFile, "\"event\":\"agent_mail_seen\""));
        assertFalse(countLinesContaining(auditFile, "hello") > 0);
    }
}
