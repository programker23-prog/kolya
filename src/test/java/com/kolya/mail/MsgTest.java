package com.kolya.mail;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class MsgTest {

    @Test
    public void idempotencyKeyPrefersEntryId() {
        Msg msg = new Msg("entry-1", "msg-1", "ivan@example.com", "Hi", "body", "2026-08-14T09:00:00Z");
        assertEquals("entry-1", msg.idempotencyKey());
    }

    @Test
    public void idempotencyKeyFallsBackToMessageIdWhenEntryIdMissing() {
        Msg msg = new Msg(null, "msg-1", "ivan@example.com", "Hi", "body", "2026-08-14T09:00:00Z");
        assertEquals("msg-1", msg.idempotencyKey());

        Msg blankEntryId = new Msg("", "msg-2", "ivan@example.com", "Hi", "body", "2026-08-14T09:00:00Z");
        assertEquals("msg-2", blankEntryId.idempotencyKey());
    }
}
