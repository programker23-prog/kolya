package com.kolya.config;

import org.junit.Test;

import java.io.File;
import java.net.URISyntaxException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class ConfigLoaderTest {

    private File fixture() throws URISyntaxException {
        return new File(getClass().getClassLoader().getResource("config-test.yaml").toURI());
    }

    @Test
    public void loadsAllSectionsFromYaml() throws Exception {
        AppConfig config = new ConfigLoader().load(fixture());

        assertEquals("https://api.openai.com/v1/chat/completions", config.getLlm().getEndpoint());
        assertEquals("gpt-4o-mini", config.getLlm().getModel());
        assertEquals("OPENAI_API_KEY", config.getLlm().getApiKeyEnv());
        assertEquals(15000, config.getLlm().getTimeoutMs());

        assertEquals(6, config.getAgent().getMaxSteps());

        assertEquals("./data", config.getStore().getPath());

        assertEquals("mock", config.getMail().getChannel());
        assertEquals(30, config.getMail().getPollSeconds());
        assertEquals("Outlook", config.getMail().getProfile());
        assertEquals("Inbox", config.getMail().getFolder());

        assertEquals("KOLYA_AUDIT_HMAC_KEY", config.getAudit().getHmacKeyEnv());

        assertFalse(config.getWeb().isEnabled());
        assertEquals(8765, config.getWeb().getPort());
    }
}
