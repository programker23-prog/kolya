package com.kolya.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kolya.agent.EmailProcessor;
import com.kolya.audit.AuditRecord;
import com.kolya.mail.MockMailChannel;
import com.kolya.mail.Msg;
import com.kolya.store.Reminder;
import com.kolya.store.ReminderStore;
import com.kolya.store.SeenStore;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Minimal local status dashboard, added on top of the assignment's original scope at
 * the user's request. Deliberately dependency-free (the JDK's own HttpServer, no new
 * Maven dependency), loopback-only, and every endpoint only ever surfaces data that is
 * already PII-scrubbed elsewhere (ReminderStore text is user-authored reminder content
 * the user asked to store; /api/audit reuses AuditLogger's existing hash-only fields
 * and never reads raw email bodies).
 */
public class DashboardServer {

    private static final Logger log = LoggerFactory.getLogger(DashboardServer.class);
    private static final int MAX_AUDIT_LINES = 50;

    private final int requestedPort;
    private final ReminderStore reminderStore;
    private final SeenStore seenStore;
    private final File auditFile;
    private final EmailProcessor emailProcessor;
    private final MockMailChannel mockMailChannel;
    private final ObjectMapper mapper = new ObjectMapper();

    private HttpServer server;

    /**
     * @param mockMailChannel nullable -- only present when Kolya is running with
     *                         mail.channel: mock. Powers /api/seed-email, which lets
     *                         the agent be exercised interactively (type an email,
     *                         poll, watch the reply) on machines that can never run
     *                         OutlookMailChannel, e.g. macOS, since JACOB/COM
     *                         automation is Windows-only and Outlook for Mac has no
     *                         COM object model at all.
     */
    public DashboardServer(int port, ReminderStore reminderStore, SeenStore seenStore,
                            File auditFile, EmailProcessor emailProcessor, MockMailChannel mockMailChannel) {
        this.requestedPort = port;
        this.reminderStore = reminderStore;
        this.seenStore = seenStore;
        this.auditFile = auditFile;
        this.emailProcessor = emailProcessor;
        this.mockMailChannel = mockMailChannel;
    }

    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", requestedPort), 0);
        server.createContext("/", this::handleIndex);
        server.createContext("/api/status", this::handleStatus);
        server.createContext("/api/reminders", this::handleReminders);
        server.createContext("/api/audit", this::handleAudit);
        server.createContext("/api/poll", this::handlePoll);
        server.createContext("/api/seed-email", this::handleSeedEmail);
        server.createContext("/api/replies", this::handleReplies);
        server.setExecutor(null);
        server.start();
        log.info("event=dashboard_started port={}", getPort());
    }

    public int getPort() {
        return server.getAddress().getPort();
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private void handleIndex(HttpExchange exchange) throws IOException {
        if (!"GET".equals(exchange.getRequestMethod())) {
            sendResponse(exchange, 405, "text/plain", "method not allowed");
            return;
        }
        byte[] html;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("dashboard.html")) {
            html = in != null ? readAll(in)
                    : "<!doctype html><html><body>dashboard.html missing</body></html>"
                            .getBytes(StandardCharsets.UTF_8);
        }
        sendResponseBytes(exchange, 200, "text/html; charset=utf-8", html);
    }

    private void handleStatus(HttpExchange exchange) throws IOException {
        ObjectNode status = mapper.createObjectNode();
        status.put("reminderCount", safeReminderCount());
        status.put("seenCount", seenStore.size());
        sendJson(exchange, status);
    }

    private void handleReminders(HttpExchange exchange) throws IOException {
        ArrayNode items = mapper.createArrayNode();
        try {
            for (Reminder r : reminderStore.list()) {
                ObjectNode node = items.addObject();
                node.put("id", r.getId());
                node.put("text", r.getText());
                node.put("dueIso", r.getDueIso());
            }
        } catch (IOException e) {
            log.warn("event=dashboard_error operation=reminders reason={}", e.getMessage());
        }
        ObjectNode root = mapper.createObjectNode();
        root.set("reminders", items);
        sendJson(exchange, root);
    }

    private void handleAudit(HttpExchange exchange) throws IOException {
        ArrayNode items = mapper.createArrayNode();
        if (auditFile.exists()) {
            List<String> lines = Files.readAllLines(auditFile.toPath(), StandardCharsets.UTF_8);
            int start = Math.max(0, lines.size() - MAX_AUDIT_LINES);
            for (int i = start; i < lines.size(); i++) {
                if (lines.get(i).isEmpty()) {
                    continue;
                }
                try {
                    AuditRecord record = mapper.readValue(lines.get(i), AuditRecord.class);
                    ObjectNode node = items.addObject();
                    node.put("ts", record.getTs());
                    node.put("event", record.getEvent());
                    node.put("tool", record.getTool());
                    node.put("detailsHash", record.getDetailsHash());
                } catch (IOException e) {
                    log.warn("event=dashboard_error operation=audit_parse reason={}", e.getMessage());
                }
            }
        }
        ObjectNode root = mapper.createObjectNode();
        root.set("audit", items);
        sendJson(exchange, root);
    }

    private void handlePoll(HttpExchange exchange) throws IOException {
        if (!"POST".equals(exchange.getRequestMethod())) {
            sendResponse(exchange, 405, "text/plain", "method not allowed");
            return;
        }
        int processed = emailProcessor.pollOnce();
        ObjectNode root = mapper.createObjectNode();
        root.put("processed", processed);
        sendJson(exchange, root);
    }

    private void handleSeedEmail(HttpExchange exchange) throws IOException {
        if (!"POST".equals(exchange.getRequestMethod())) {
            sendResponse(exchange, 405, "text/plain", "method not allowed");
            return;
        }
        if (mockMailChannel == null) {
            sendJsonError(exchange, 400, "seed-email requires mail.channel: mock");
            return;
        }

        JsonNode body;
        try (InputStream in = exchange.getRequestBody()) {
            body = mapper.readTree(readAll(in));
        } catch (Exception e) {
            sendJsonError(exchange, 400, "invalid JSON body");
            return;
        }

        String from = body.path("from").asText("test@example.com");
        String subject = body.path("subject").asText("");
        String text = body.path("body").asText("");
        String entryId = "seed-" + UUID.randomUUID();

        Msg msg = new Msg(entryId, entryId, from, subject, text, Instant.now().toString());
        mockMailChannel.seedUnread(msg);
        log.info("event=dashboard_seed_email entryId={}", entryId);

        ObjectNode response = mapper.createObjectNode();
        response.put("entryId", entryId);
        sendJson(exchange, response);
    }

    private void handleReplies(HttpExchange exchange) throws IOException {
        ArrayNode items = mapper.createArrayNode();
        if (mockMailChannel != null) {
            for (MockMailChannel.SentReply reply : mockMailChannel.getSentReplies()) {
                ObjectNode node = items.addObject();
                node.put("entryId", reply.getOriginalMessage().getEntryId());
                node.put("replyText", reply.getReplyText());
            }
        }
        ObjectNode root = mapper.createObjectNode();
        root.set("replies", items);
        sendJson(exchange, root);
    }

    private void sendJsonError(HttpExchange exchange, int status, String message) throws IOException {
        ObjectNode body = mapper.createObjectNode();
        body.put("error", message);
        sendResponse(exchange, status, "application/json; charset=utf-8", body.toString());
    }

    private int safeReminderCount() {
        try {
            return reminderStore.list().size();
        } catch (IOException e) {
            log.warn("event=dashboard_error operation=status reason={}", e.getMessage());
            return -1;
        }
    }

    private void sendJson(HttpExchange exchange, ObjectNode body) throws IOException {
        sendResponse(exchange, 200, "application/json; charset=utf-8", body.toString());
    }

    private void sendResponse(HttpExchange exchange, int status, String contentType, String body) throws IOException {
        sendResponseBytes(exchange, status, contentType, body.getBytes(StandardCharsets.UTF_8));
    }

    private void sendResponseBytes(HttpExchange exchange, int status, String contentType, byte[] body)
            throws IOException {
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(body);
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }
}
