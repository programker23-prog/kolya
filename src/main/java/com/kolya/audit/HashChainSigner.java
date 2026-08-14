package com.kolya.audit;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;

/** HMAC-SHA256 over prevHash + a canonical (pipe-delimited) record representation. */
public class HashChainSigner {

    private static final String ALGORITHM = "HmacSHA256";

    private final byte[] key;

    public HashChainSigner(byte[] key) {
        this.key = key;
    }

    public String sign(String prevHash, String canonicalRecord) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(key, ALGORITHM));
            byte[] input = (prevHash + canonicalRecord).getBytes(StandardCharsets.UTF_8);
            byte[] output = mac.doFinal(input);
            return toHex(output);
        } catch (Exception e) {
            throw new IllegalStateException("failed to compute HMAC", e);
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}
