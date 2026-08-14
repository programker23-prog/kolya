package com.kolya.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedWriter;
import java.io.FileWriter;
import java.io.IOException;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * Append-only, HMAC hash-chained audit log. Every record stores a hash of any
 * potentially sensitive "details" (e.g. tool arguments), never the plaintext, and is
 * chained to the previous record's HMAC so tampering or reordering is detectable via
 * verifyChain().
 */
public class AuditLogger {

    private static final Logger log = LoggerFactory.getLogger(AuditLogger.class);
    private static final String GENESIS = "GENESIS";

    private final File file;
    private final Clock clock;
    private final HashChainSigner signer;
    private final ObjectMapper mapper = new ObjectMapper();

    private long seq;
    private String lastHash;

    public AuditLogger(File file, byte[] hmacKey, Clock clock) {
        this.file = file;
        this.clock = clock;
        this.signer = new HashChainSigner(hmacKey);
        loadState();
    }

    private void loadState() {
        seq = 0;
        lastHash = GENESIS;
        if (!file.exists()) {
            return;
        }
        try {
            List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
            for (String line : lines) {
                if (line.isEmpty()) {
                    continue;
                }
                AuditRecord record = mapper.readValue(line, AuditRecord.class);
                seq = record.getSeq();
                lastHash = record.getHmac();
            }
        } catch (IOException e) {
            throw new IllegalStateException("failed to load audit log from " + file, e);
        }
    }

    public synchronized void log(String event, String entryId, String tool, String detailsForHashing) {
        seq++;
        AuditRecord record = new AuditRecord();
        record.setSeq(seq);
        record.setTs(Instant.now(clock).toString());
        record.setEvent(event);
        record.setEntryId(entryId);
        record.setTool(tool);
        record.setDetailsHash(detailsForHashing == null ? null : "sha256:" + sha256Hex(detailsForHashing));
        record.setPrevHash(lastHash);

        String hmac = signer.sign(lastHash, canonical(record));
        record.setHmac(hmac);

        append(record);
        lastHash = hmac;
    }

    public synchronized boolean verifyChain() {
        if (!file.exists()) {
            return true;
        }
        try {
            List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
            String prev = GENESIS;
            for (String line : lines) {
                if (line.isEmpty()) {
                    continue;
                }
                AuditRecord record = mapper.readValue(line, AuditRecord.class);
                if (!prev.equals(record.getPrevHash())) {
                    return false;
                }
                String expectedHmac = signer.sign(prev, canonical(record));
                if (!expectedHmac.equals(record.getHmac())) {
                    return false;
                }
                prev = record.getHmac();
            }
            return true;
        } catch (IOException e) {
            log.warn("event=audit_verify_failed reason={}", e.getMessage());
            return false;
        }
    }

    private String canonical(AuditRecord r) {
        return r.getSeq() + "|" + nullToEmpty(r.getTs()) + "|" + nullToEmpty(r.getEvent()) + "|"
                + nullToEmpty(r.getEntryId()) + "|" + nullToEmpty(r.getTool()) + "|"
                + nullToEmpty(r.getDetailsHash()) + "|" + nullToEmpty(r.getPrevHash());
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    private void append(AuditRecord record) {
        File parent = file.getParentFile();
        if (parent != null) {
            parent.mkdirs();
        }
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(file, true))) {
            writer.write(mapper.writeValueAsString(record));
            writer.newLine();
            writer.flush();
        } catch (IOException e) {
            log.warn("event=audit_write_failed reason={}", e.getMessage());
        }
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
