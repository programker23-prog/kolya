package com.kolya.mail;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** In-memory MailChannel for tests and for running Kolya without a real Outlook install. */
public class MockMailChannel implements MailChannel {

    private final List<Msg> unread = new ArrayList<>();
    private final List<SentReply> sentReplies = new ArrayList<>();

    public void seedUnread(Msg msg) {
        unread.add(msg);
    }

    @Override
    public List<Msg> fetchUnread() {
        return Collections.unmodifiableList(new ArrayList<>(unread));
    }

    @Override
    public void reply(Msg msg, String replyText) {
        sentReplies.add(new SentReply(msg, replyText));
    }

    public List<SentReply> getSentReplies() {
        return Collections.unmodifiableList(sentReplies);
    }

    public static class SentReply {
        private final Msg originalMessage;
        private final String replyText;

        SentReply(Msg originalMessage, String replyText) {
            this.originalMessage = originalMessage;
            this.replyText = replyText;
        }

        public Msg getOriginalMessage() {
            return originalMessage;
        }

        public String getReplyText() {
            return replyText;
        }
    }
}
