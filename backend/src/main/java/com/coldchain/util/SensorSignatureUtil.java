package com.coldchain.util;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * Signs and verifies IoT sensor telemetry payloads with HMAC-SHA256.
 * Prevents outsiders from sending fake temperature spikes to our webhook.
 */
public final class SensorSignatureUtil {

    private SensorSignatureUtil() {
    }

    public static String signPayload(String payload, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] rawHmac = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(rawHmac);
        } catch (Exception ex) {
            throw new IllegalStateException("Could not compute HMAC signature", ex);
        }
    }

    public static boolean verifySignature(String payload, String providedSig, String secret) {
        if (providedSig == null || providedSig.isBlank()) {
            return false;
        }
        String expected = signPayload(payload, secret);
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                providedSig.trim().toLowerCase().getBytes(StandardCharsets.UTF_8)
        );
    }
}
