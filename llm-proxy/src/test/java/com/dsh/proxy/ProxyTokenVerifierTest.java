package com.dsh.proxy;

import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ProxyTokenVerifierTest {

    private static final String SECRET = "unit-test-proxy-secret";
    private final ProxyTokenVerifier verifier = new ProxyTokenVerifier(SECRET);

    @Test
    void verifiesUserAndSessionId() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();

        Optional<ProxyTokenVerifier.Verified> verified = verifier.verify(token(userId, sessionId));

        assertTrue(verified.isPresent());
        assertEquals(userId, verified.get().userId());
        assertEquals(sessionId, verified.get().sessionId());
    }

    @Test
    void acceptsLegacyTokensWithoutSessionId() throws Exception {
        UUID userId = UUID.randomUUID();

        Optional<ProxyTokenVerifier.Verified> verified = verifier.verify(token(userId, null));

        assertTrue(verified.isPresent());
        assertEquals(userId, verified.get().userId());
        assertNull(verified.get().sessionId());
    }

    @Test
    void rejectsTamperedTokens() throws Exception {
        UUID userId = UUID.randomUUID();
        String valid = token(userId, UUID.randomUUID());
        String tampered = valid.substring(0, valid.length() - 2) + "AA";

        assertTrue(verifier.verify(tampered).isEmpty());
        assertTrue(verifier.verify(null).isEmpty());
        assertTrue(verifier.verify("not-a-token").isEmpty());
    }

    private String token(UUID userId, UUID sessionId) throws Exception {
        String payload = userId + (sessionId == null ? "" : "|" + sessionId);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String signature = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        return "pk_" + Base64.getUrlEncoder().withoutPadding()
                .encodeToString((payload + "." + signature).getBytes(StandardCharsets.UTF_8));
    }
}
