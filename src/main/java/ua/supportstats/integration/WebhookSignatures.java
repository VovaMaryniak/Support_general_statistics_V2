package ua.supportstats.integration;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Перевірка підписів вебхуків (HMAC-SHA256), порівняння за сталий час. */
public final class WebhookSignatures {
    private WebhookSignatures() {
    }

    public static String hmacHex(String secret, byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(body));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static boolean matches(String secret, byte[] body, String signatureHex) {
        if (secret == null || secret.isBlank() || signatureHex == null || signatureHex.isBlank()) return false;
        byte[] expected = hmacHex(secret, body).getBytes(StandardCharsets.US_ASCII);
        byte[] given = signatureHex.strip().toLowerCase().getBytes(StandardCharsets.US_ASCII);
        return MessageDigest.isEqual(expected, given);
    }
}
