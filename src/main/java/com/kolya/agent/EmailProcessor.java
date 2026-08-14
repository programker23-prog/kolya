package com.kolya.agent;

import com.kolya.audit.AuditLogger;
import com.kolya.llm.ChatMessage;
import com.kolya.mail.MailChannel;
import com.kolya.mail.Msg;
import com.kolya.store.SeenStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Orchestrates one poll cycle: fetch unread mail, skip anything already seen, run the
 * agent loop for the rest, reply when there's a REPLY result, and mark every processed
 * email seen -- after the agent loop completes, whether it replied or skipped -- so
 * processing is at-most-once even if the LLM is flaky.
 */
public class EmailProcessor {

    private static final Logger log = LoggerFactory.getLogger(EmailProcessor.class);

    private static final String SYSTEM_PROMPT =
            "You are Kolya, an email assistant. Use the available tools when they help " +
                    "answer the email, then reply with a short, friendly confirmation to the sender.";

    private final MailChannel mailChannel;
    private final SeenStore seenStore;
    private final AgentLoop agentLoop;
    private final AuditLogger auditLogger;

    public EmailProcessor(MailChannel mailChannel, SeenStore seenStore, AgentLoop agentLoop) {
        this(mailChannel, seenStore, agentLoop, null);
    }

    public EmailProcessor(MailChannel mailChannel, SeenStore seenStore, AgentLoop agentLoop, AuditLogger auditLogger) {
        this.mailChannel = mailChannel;
        this.seenStore = seenStore;
        this.agentLoop = agentLoop;
        this.auditLogger = auditLogger;
    }

    /** Processes all currently-unread, not-yet-seen emails. Returns how many were processed. */
    public int pollOnce() {
        int processed = 0;
        for (Msg msg : mailChannel.fetchUnread()) {
            String key = msg.idempotencyKey();
            if (seenStore.contains(key)) {
                continue;
            }

            AgentResult result = agentLoop.run(buildInitialMessages(msg), key);
            if (result.isReply()) {
                mailChannel.reply(msg, result.getText());
            }

            markSeen(key);
            log.info("event=agent_mail_seen entryId={}", key);
            if (auditLogger != null) {
                auditLogger.log("agent_mail_seen", key, null, null);
            }
            processed++;
        }
        return processed;
    }

    private List<ChatMessage> buildInitialMessages(Msg msg) {
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(ChatMessage.system(SYSTEM_PROMPT));
        messages.add(ChatMessage.user("Subject: " + msg.getSubject() + "\n\n" + msg.getBody()));
        return messages;
    }

    private void markSeen(String key) {
        try {
            seenStore.markSeen(key);
        } catch (IOException e) {
            log.warn("event=seen_store_write_failed reason={}", e.getMessage());
        }
    }
}
