package com.kolya.config;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class SecretResolverTest {

    @Test
    public void requireEnvReturnsValueWhenSet() {
        // PATH is reliably set in any shell environment this test could run under.
        String value = SecretResolver.requireEnv("PATH");
        assertEquals(System.getenv("PATH"), value);
    }

    @Test
    public void requireEnvThrowsNamingTheMissingVariable() {
        String missingVar = "KOLYA_TEST_VAR_DOES_NOT_EXIST_9138";
        try {
            SecretResolver.requireEnv(missingVar);
            fail("expected IllegalStateException");
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage().contains(missingVar));
        }
    }

    @Test
    public void resolveWithInsecureFallbackReturnsFallbackWhenUnset() {
        String value = SecretResolver.resolveWithInsecureFallback(
                "KOLYA_TEST_VAR_DOES_NOT_EXIST_9138", "fallback-value");
        assertEquals("fallback-value", value);
    }

    @Test
    public void resolveWithInsecureFallbackReturnsEnvValueWhenSet() {
        String value = SecretResolver.resolveWithInsecureFallback("PATH", "fallback-value");
        assertEquals(System.getenv("PATH"), value);
    }
}
