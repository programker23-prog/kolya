package com.kolya.mail;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class MockMailChannelTest {

    @Test
    public void fetchUnreadReturnsSeededMessages() {
        Msg msg1 = new Msg("entry-1", "msg-1", "ivan@example.com", "Hello", "call me", "2026-08-14T09:00:00Z");
        Msg msg2 = new Msg("entry-2", "msg-2", "olga@example.com", "Hi", "what's up", "2026-08-14T09:05:00Z");
        MockMailChannel channel = new MockMailChannel();
        channel.seedUnread(msg1);
        channel.seedUnread(msg2);

        List<Msg> unread = channel.fetchUnread();

        assertEquals(2, unread.size());
        assertEquals("entry-1", unread.get(0).getEntryId());
        assertEquals("entry-2", unread.get(1).getEntryId());
    }

    @Test
    public void replyRecordsSentReplyForAssertion() {
        Msg msg = new Msg("entry-1", "msg-1", "ivan@example.com", "Hello", "call me", "2026-08-14T09:00:00Z");
        MockMailChannel channel = new MockMailChannel();
        channel.seedUnread(msg);

        channel.reply(msg, "Sure, I'll call you.");

        List<MockMailChannel.SentReply> sent = channel.getSentReplies();
        assertEquals(1, sent.size());
        assertEquals("entry-1", sent.get(0).getOriginalMessage().getEntryId());
        assertEquals("Sure, I'll call you.", sent.get(0).getReplyText());
    }

    @Test
    public void fetchUnreadDoesNotIncludeMessagesNotSeeded() {
        MockMailChannel channel = new MockMailChannel();
        assertTrue(channel.fetchUnread().isEmpty());
    }
}
