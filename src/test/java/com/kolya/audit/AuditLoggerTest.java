package com.kolya.audit;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AuditLoggerTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private File auditFile;
    private byte[] key;
    private Clock clock;

    @Before
    public void setUp() {
        auditFile = new File(tempFolder.getRoot(), "audit.jsonl");
        key = "test-hmac-key".getBytes(StandardCharsets.UTF_8);
        clock = Clock.fixed(Instant.parse("2026-08-14T09:00:00Z"), ZoneOffset.UTC);
    }

    @Test
    public void chainOfThreeRecordsVerifiesSuccessfully() {
        AuditLogger logger = new AuditLogger(auditFile, key, clock);

        logger.log("agent_mail_seen", "entry-1", null, "highly sensitive email body");
        logger.log("agent_tool_call", "entry-1", "add_reminder", "call Ivan at 10am");
        logger.log("agent_mail_seen", "entry-2", null, "another sensitive email body");

        assertTrue(logger.verifyChain());
    }

    @Test
    public void tamperedLineFailsVerification() throws Exception {
        AuditLogger logger = new AuditLogger(auditFile, key, clock);
        logger.log("agent_mail_seen", "entry-1", null, "sensitive body");
        logger.log("agent_tool_call", "entry-1", "add_reminder", "call Ivan at 10am");

        List<String> lines = Files.readAllLines(auditFile.toPath(), StandardCharsets.UTF_8);
        String tampered = lines.get(0).replace("agent_mail_seen", "agent_mail_seen_TAMPERED");
        Files.write(auditFile.toPath(), (tampered + System.lineSeparator() + lines.get(1) + System.lineSeparator())
                .getBytes(StandardCharsets.UTF_8));

        assertFalse(logger.verifyChain());
    }

    @Test
    public void neverStoresRawPiiOnlyHashes() throws Exception {
        AuditLogger logger = new AuditLogger(auditFile, key, clock);
        String secretBody = "SuperSecretEmailBodyContent12345";

        logger.log("agent_mail_seen", "entry-1", null, secretBody);

        String fileContent = new String(Files.readAllBytes(auditFile.toPath()), StandardCharsets.UTF_8);
        assertFalse(fileContent.contains(secretBody));
    }
}
