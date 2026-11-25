package com.dsh.platform.runtime;

import com.dsh.platform.config.PlatformProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

/**
 * Issues short, verifiable tokens that session containers use as their LLM API key.
 * The real platform key never leaves the proxy.
 */
@Component
@RequiredArgsConstructor
public class ProxyTokenService {

    private final PlatformProperties properties;

    public String issue(UUID userId, UUID sessionId) {
        String payload = userId + (sessionId == null ? "" : "|" + sessionId);
        String signature = sign(payload);
        return "pk_" + Base64.getUrlEncoder().withoutPadding()
                .encodeToString((payload + "." + signature).getBytes(StandardCharsets.UTF_8));
    }

    private String sign(String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(
                    properties.getProxy().getSigningSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("Cannot sign proxy token", e);
        }
    }
}
