package com.kolya.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kolya.agent.AgentLoop;
import com.kolya.agent.EmailProcessor;
import com.kolya.audit.AuditLogger;
import com.kolya.llm.ChatResult;
import com.kolya.llm.MockLlmClient;
import com.kolya.mail.MockMailChannel;
import com.kolya.mail.Msg;
import com.kolya.store.ReminderStore;
import com.kolya.store.SeenStore;
import com.kolya.tools.AddReminderTool;
import com.kolya.tools.ToolRegistry;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.time.Clock;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DashboardServerTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private final ObjectMapper mapper = new ObjectMapper();
    private final OkHttpClient http = new OkHttpClient();

    private DashboardServer dashboard;
    private ReminderStore reminderStore;
    private MockMailChannel mailChannel;
    private MockLlmClient llm;
    private String baseUrl;

    @Before
    public void setUp() throws Exception {
        reminderStore = new ReminderStore(new File(tempFolder.getRoot(), "reminders.json"));
        SeenStore seenStore = new SeenStore(new File(tempFolder.getRoot(), "seen.txt"));
        File auditFile = new File(tempFolder.getRoot(), "audit.jsonl");
        AuditLogger auditLogger = new AuditLogger(auditFile, "test-key".getBytes(StandardCharsets.UTF_8), Clock.systemUTC());

        ToolRegistry registry = new ToolRegistry();
        registry.register(new AddReminderTool(reminderStore));

        mailChannel = new MockMailChannel();
        llm = new MockLlmClient();
        AgentLoop agentLoop = new AgentLoop(llm, registry, 6, auditLogger);
        EmailProcessor processor = new EmailProcessor(mailChannel, seenStore, agentLoop, auditLogger);

        dashboard = new DashboardServer(0, reminderStore, seenStore, auditFile, processor, mailChannel);
        dashboard.start();
        baseUrl = "http://127.0.0.1:" + dashboard.getPort();
    }

    @After
    public void tearDown() {
        dashboard.stop();
    }

    @Test
    public void indexServesHtmlShell() throws Exception {
        Response response = http.newCall(new Request.Builder().url(baseUrl + "/").build()).execute();

        assertEquals(200, response.code());
        String body = response.body().string();
        assertTrue(body.contains("<html") || body.contains("<!DOCTYPE") || body.contains("<!doctype"));
    }

    @Test
    public void statusReportsReminderAndSeenCounts() throws Exception {
        reminderStore.add("call Ivan", "2026-08-15T10:00:00Z");

        Response response = http.newCall(new Request.Builder().url(baseUrl + "/api/status").build()).execute();
        JsonNode json = mapper.readTree(response.body().string());

        assertEquals(1, json.get("reminderCount").asInt());
        assertEquals(0, json.get("seenCount").asInt());
    }

    @Test
    public void remindersEndpointListsStoredReminders() throws Exception {
        reminderStore.add("call Ivan", "2026-08-15T10:00:00Z");

        Response response = http.newCall(new Request.Builder().url(baseUrl + "/api/reminders").build()).execute();
        JsonNode json = mapper.readTree(response.body().string());

        assertEquals(1, json.get("reminders").size());
        assertEquals("call Ivan", json.get("reminders").get(0).get("text").asText());
    }

    @Test
    public void auditEndpointNeverExposesRawEmailContent() throws Exception {
        llm.thenReturn(ChatResult.finalContent("reply"));
        mailChannel.seedUnread(new Msg("entry-1", "msg-1", "a@example.com", "subj",
                "a very secret email body", "2026-08-14T09:00:00Z"));
        // Drive one poll through the real processor to populate the audit log.
        dashboardPollOnce();

        Response response = http.newCall(new Request.Builder().url(baseUrl + "/api/audit").build()).execute();
        String body = response.body().string();

        assertTrue(body.contains("agent_mail_seen"));
        assertFalse(body.contains("a very secret email body"));
    }

    @Test
    public void pollEndpointTriggersEmailProcessorAndReturnsCount() throws Exception {
        llm.thenReturn(ChatResult.finalContent("reply"));
        mailChannel.seedUnread(new Msg("entry-1", "msg-1", "a@example.com", "s", "b", "2026-08-14T09:00:00Z"));

        Response response = http.newCall(new Request.Builder()
                .url(baseUrl + "/api/poll")
                .post(RequestBody.create(new byte[0], null))
                .build()).execute();
        JsonNode json = mapper.readTree(response.body().string());

        assertEquals(200, response.code());
        assertEquals(1, json.get("processed").asInt());
        assertEquals(1, mailChannel.getSentReplies().size());
    }

    private void dashboardPollOnce() throws Exception {
        http.newCall(new Request.Builder()
                .url(baseUrl + "/api/poll")
                .post(RequestBody.create(new byte[0], null))
                .build()).execute().close();
    }

    @Test
    public void seedEmailAddsAnUnreadMessageToTheMockChannel() throws Exception {
        llm.thenReturn(ChatResult.finalContent("auto-reply"));
        String payload = "{\"from\":\"ivan@example.com\",\"subject\":\"hi\",\"body\":\"remind me to call Ivan\"}";

        Response seedResponse = http.newCall(new Request.Builder()
                .url(baseUrl + "/api/seed-email")
                .post(RequestBody.create(payload, okhttp3.MediaType.get("application/json")))
                .build()).execute();
        assertEquals(200, seedResponse.code());

        Response pollResponse = http.newCall(new Request.Builder()
                .url(baseUrl + "/api/poll")
                .post(RequestBody.create(new byte[0], null))
                .build()).execute();
        JsonNode pollJson = mapper.readTree(pollResponse.body().string());

        assertEquals(1, pollJson.get("processed").asInt());
        assertEquals(1, mailChannel.getSentReplies().size());
        assertEquals("auto-reply", mailChannel.getSentReplies().get(0).getReplyText());
    }

    @Test
    public void seedEmailIsUnsupportedWhenNoMockChannelIsWired() throws Exception {
        DashboardServer dashboardWithoutMock = new DashboardServer(
                0, reminderStore, new SeenStore(new File(tempFolder.getRoot(), "seen2.txt")), null, null, null);
        dashboardWithoutMock.start();
        try {
            String baseUrl2 = "http://127.0.0.1:" + dashboardWithoutMock.getPort();
            Response response = http.newCall(new Request.Builder()
                    .url(baseUrl2 + "/api/seed-email")
                    .post(RequestBody.create("{}", okhttp3.MediaType.get("application/json")))
                    .build()).execute();

            assertEquals(400, response.code());
        } finally {
            dashboardWithoutMock.stop();
        }
    }

    @Test
    public void repliesEndpointExposesMockChannelSentReplies() throws Exception {
        llm.thenReturn(ChatResult.finalContent("Sure, I will call Ivan."));
        mailChannel.seedUnread(new Msg("entry-1", "msg-1", "ivan@example.com", "hi",
                "remind me to call Ivan", "2026-08-14T09:00:00Z"));
        dashboardPollOnce();

        Response response = http.newCall(new Request.Builder().url(baseUrl + "/api/replies").build()).execute();
        JsonNode json = mapper.readTree(response.body().string());

        assertEquals(1, json.get("replies").size());
        assertEquals("entry-1", json.get("replies").get(0).get("entryId").asText());
        assertEquals("Sure, I will call Ivan.", json.get("replies").get(0).get("replyText").asText());
    }
}
