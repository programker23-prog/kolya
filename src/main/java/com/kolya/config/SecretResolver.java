package com.kolya.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Resolves secrets exclusively from environment variables named in config -- never a
 * literal value in config or code. AppConfig only ever stores the variable *name*.
 */
public class SecretResolver {

    private static final Logger log = LoggerFactory.getLogger(SecretResolver.class);

    private SecretResolver() {
    }

    /** Strict resolution for external credentials (e.g. the LLM API key): fails hard. */
    public static String requireEnv(String envVarName) {
        String value = System.getenv(envVarName);
        if (value == null || value.isEmpty()) {
            throw new IllegalStateException("environment variable " + envVarName + " is not set");
        }
        return value;
    }

    /**
     * Relaxed resolution for internal hardening features (e.g. the audit HMAC key):
     * falls back to a fixed value with a WARN rather than failing hard, since an
     * unsigned-but-functioning audit chain is preferable to Kolya refusing to start.
     */
    public static String resolveWithInsecureFallback(String envVarName, String fallback) {
        String value = System.getenv(envVarName);
        if (value == null || value.isEmpty()) {
            log.warn("event=secret_fallback_used envVar={}", envVarName);
            return fallback;
        }
        return value;
    }
}
