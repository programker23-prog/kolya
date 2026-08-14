package com.kolya.mail;

public class Msg {

    private final String entryId;
    private final String messageId;
    private final String from;
    private final String subject;
    private final String body;
    private final String receivedAtIso;

    public Msg(String entryId, String messageId, String from, String subject, String body, String receivedAtIso) {
        this.entryId = entryId;
        this.messageId = messageId;
        this.from = from;
        this.subject = subject;
        this.body = body;
        this.receivedAtIso = receivedAtIso;
    }

    public String getEntryId() {
        return entryId;
    }

    public String getMessageId() {
        return messageId;
    }

    public String getFrom() {
        return from;
    }

    public String getSubject() {
        return subject;
    }

    public String getBody() {
        return body;
    }

    public String getReceivedAtIso() {
        return receivedAtIso;
    }

    /** Idempotency key: EntryID when present, otherwise Message-ID. Never subject/body. */
    public String idempotencyKey() {
        if (entryId != null && !entryId.isEmpty()) {
            return entryId;
        }
        return messageId;
    }
}
