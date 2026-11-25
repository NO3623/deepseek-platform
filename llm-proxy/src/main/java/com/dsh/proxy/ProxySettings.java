package com.dsh.proxy;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Mutable runtime configuration for the upstream key and endpoint.
 * Values start from the environment and can be rotated from the admin console
 * without restarting the proxy.
 */
@Component
public class ProxySettings {

    private volatile String apiKey;
    private volatile String upstream;

    public ProxySettings(@Value("${proxy.api-key:}") String apiKey,
                         @Value("${proxy.legacy-api-key:}") String legacyApiKey,
                         @Value("${proxy.upstream}") String upstream) {
        this.apiKey = apiKey != null && !apiKey.isBlank() ? apiKey.trim() : legacyApiKey;
        this.upstream = upstream.replaceAll("/+$", "");
    }

    public String apiKey() {
        return apiKey;
    }

    public String upstream() {
        return upstream;
    }

    public boolean configured() {
        return apiKey != null && !apiKey.isBlank();
    }

    public void update(String apiKey, String upstream) {
        if (apiKey != null && !apiKey.isBlank()) {
            this.apiKey = apiKey.trim();
        }
        if (upstream != null && !upstream.isBlank()) {
            this.upstream = upstream.trim().replaceAll("/+$", "");
        }
    }
}
