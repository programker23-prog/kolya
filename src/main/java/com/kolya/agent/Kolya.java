package com.kolya.agent;

import com.kolya.audit.AuditLogger;
import com.kolya.config.AppConfig;
import com.kolya.config.ConfigLoader;
import com.kolya.config.SecretResolver;
import com.kolya.llm.LlmClient;
import com.kolya.llm.OkHttpLlmClient;
import com.kolya.mail.MailChannel;
import com.kolya.mail.MockMailChannel;
import com.kolya.mail.OutlookMailChannel;
import com.kolya.store.ReminderStore;
import com.kolya.store.SeenStore;
import com.kolya.tools.AddReminderTool;
import com.kolya.tools.CurrentDateTimeTool;
import com.kolya.tools.FindItemsTool;
import com.kolya.tools.ToolRegistry;
import com.kolya.web.DashboardServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.time.Clock;

public class Kolya {

    private static final Logger log = LoggerFactory.getLogger(Kolya.class);
    private static final String INSECURE_DEFAULT_AUDIT_KEY = "kolya-insecure-default-audit-key";

    public static void main(String[] args) throws Exception {
        String configPath = args.length > 0 ? args[0] : "config.yaml";
        AppConfig config = new ConfigLoader().load(new File(configPath));

        String apiKey = SecretResolver.requireEnv(config.getLlm().getApiKeyEnv());
        LlmClient llmClient = new OkHttpLlmClient(
                config.getLlm().getEndpoint(), config.getLlm().getModel(), apiKey, config.getLlm().getTimeoutMs());

        MailChannel mailChannel = buildMailChannel(config);
        Wiring wiring = buildWiring(config, mailChannel, llmClient);

        if (config.getWeb() != null && config.getWeb().isEnabled()) {
            MockMailChannel mockChannel = mailChannel instanceof MockMailChannel ? (MockMailChannel) mailChannel : null;
            DashboardServer dashboard = new DashboardServer(
                    config.getWeb().getPort(), wiring.reminderStore, wiring.seenStore,
                    wiring.auditFile, wiring.processor, mockChannel);
            dashboard.start();
        }

        log.info("event=kolya_started channel={} pollSeconds={}",
                config.getMail().getChannel(), config.getMail().getPollSeconds());

        while (true) {
            try {
                wiring.processor.pollOnce();
            } catch (RuntimeException e) {
                log.warn("event=poll_cycle_failed reason={}", e.getMessage());
            }
            Thread.sleep(config.getMail().getPollSeconds() * 1000L);
        }
    }

    private static MailChannel buildMailChannel(AppConfig config) {
        String channel = config.getMail().getChannel();
        if ("mock".equals(channel)) {
            return new MockMailChannel();
        }
        if ("outlook".equals(channel)) {
            // Native DLL directory: target/natives, produced by maven-dependency-plugin
            // at package time and expected to sit next to the fat jar at runtime.
            return new OutlookMailChannel(new File("natives"), config.getMail().getFolder());
        }
        throw new IllegalArgumentException("unsupported mail.channel: " + channel);
    }

    static EmailProcessor buildEmailProcessor(AppConfig config, MailChannel mailChannel, LlmClient llmClient) {
        return buildWiring(config, mailChannel, llmClient).processor;
    }

    private static Wiring buildWiring(AppConfig config, MailChannel mailChannel, LlmClient llmClient) {
        File storeDir = new File(config.getStore().getPath());
        storeDir.mkdirs();

        ReminderStore reminderStore = new ReminderStore(new File(storeDir, "reminders.json"));
        SeenStore seenStore = new SeenStore(new File(storeDir, "seen.txt"));

        String hmacKey = SecretResolver.resolveWithInsecureFallback(
                config.getAudit().getHmacKeyEnv(), INSECURE_DEFAULT_AUDIT_KEY);
        File auditFile = new File(storeDir, "audit.jsonl");
        AuditLogger auditLogger = new AuditLogger(auditFile, hmacKey.getBytes(StandardCharsets.UTF_8), Clock.systemUTC());

        ToolRegistry registry = new ToolRegistry();
        registry.register(new CurrentDateTimeTool(Clock.systemUTC()));
        registry.register(new AddReminderTool(reminderStore));
        registry.register(new FindItemsTool(reminderStore));

        AgentLoop agentLoop = new AgentLoop(llmClient, registry, config.getAgent().getMaxSteps(), auditLogger);
        EmailProcessor processor = new EmailProcessor(mailChannel, seenStore, agentLoop, auditLogger);

        return new Wiring(reminderStore, seenStore, auditFile, processor);
    }

    private static final class Wiring {
        final ReminderStore reminderStore;
        final SeenStore seenStore;
        final File auditFile;
        final EmailProcessor processor;

        Wiring(ReminderStore reminderStore, SeenStore seenStore, File auditFile, EmailProcessor processor) {
            this.reminderStore = reminderStore;
            this.seenStore = seenStore;
            this.auditFile = auditFile;
            this.processor = processor;
        }
    }
}
