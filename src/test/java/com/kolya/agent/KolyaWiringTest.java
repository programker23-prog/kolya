package com.kolya.agent;

import com.kolya.config.AppConfig;
import com.kolya.config.ConfigLoader;
import com.kolya.llm.ChatResult;
import com.kolya.llm.MockLlmClient;
import com.kolya.mail.MockMailChannel;
import com.kolya.mail.Msg;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.net.URISyntaxException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class KolyaWiringTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private File fixtureConfig() throws URISyntaxException {
        return new File(getClass().getClassLoader().getResource("config-test.yaml").toURI());
    }

    @Test
    public void wiresRealComponentsFromConfigAndRunsOnePollCleanly() throws Exception {
        AppConfig config = new ConfigLoader().load(fixtureConfig());
        config.getStore().setPath(tempFolder.getRoot().getAbsolutePath());

        MockMailChannel mailChannel = new MockMailChannel();
        mailChannel.seedUnread(new Msg("entry-1", "msg-1", "ivan@example.com", "hi", "hello", "2026-08-14T09:00:00Z"));

        MockLlmClient llm = new MockLlmClient();
        llm.thenReturn(ChatResult.finalContent("Hello back!"));

        EmailProcessor processor = Kolya.buildEmailProcessor(config, mailChannel, llm);
        int processed = processor.pollOnce();

        assertEquals(1, processed);
        assertEquals(1, mailChannel.getSentReplies().size());
        assertTrue(new File(config.getStore().getPath(), "seen.txt").exists());
        assertTrue(new File(config.getStore().getPath(), "audit.jsonl").exists());
    }
}
