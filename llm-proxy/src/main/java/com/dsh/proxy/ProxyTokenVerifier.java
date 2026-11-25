package com.dsh.proxy;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

/**
 * Verifies the short-lived per-user key issued by the platform and extracts the user id.
 */
@Component
public class ProxyTokenVerifier {

    private final byte[] secret;

    public ProxyTokenVerifier(@Value("${proxy.signing-secret}") String signingSecret) {
        this.secret = signingSecret.getBytes(StandardCharsets.UTF_8);
    }

    public record Verified(UUID userId, UUID sessionId) {
    }

    public Optional<Verified> verify(String token) {
        if (token == null || !token.startsWith("pk_")) {
            return Optional.empty();
        }
        try {
            String decoded = new String(Base64.getUrlDecoder().decode(token.substring(3)), StandardCharsets.UTF_8);
            int dot = decoded.lastIndexOf('.');
            if (dot <= 0) {
                return Optional.empty();
            }
            String payload = decoded.substring(0, dot);
            String signature = decoded.substring(dot + 1);
            byte[] expected = sign(payload);
            byte[] provided = Base64.getUrlDecoder().decode(signature);
            if (!MessageDigest.isEqual(expected, provided)) {
                return Optional.empty();
            }
            String[] parts = payload.split("\\|", 2);
            UUID userId = UUID.fromString(parts[0]);
            UUID sessionId = parts.length > 1 && !parts[1].isBlank()
                    ? UUID.fromString(parts[1]) : null;
            return Optional.of(new Verified(userId, sessionId));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    private byte[] sign(String payload) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret, "HmacSHA256"));
        return mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
    }
}
