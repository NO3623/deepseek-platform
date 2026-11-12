package com.dsh.platform.service;

import com.dsh.platform.config.PlatformProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Talks to the llm-proxy admin endpoint over the internal network so the real
 * platform key never has to pass through the browser.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LlmProxyAdminClient {

    private final PlatformProperties properties;
    private final ObjectMapper mapper;
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    public Map<String, Object> status() {
        return call("GET", "/admin/status", null);
    }

    public Map<String, Object> update(String apiKey, String upstream) {
        Map<String, Object> body = new LinkedHashMap<>();
        if (apiKey != null && !apiKey.isBlank()) {
            body.put("apiKey", apiKey.trim());
        }
        if (upstream != null && !upstream.isBlank()) {
            body.put("upstream", upstream.trim());
        }
        return call("POST", "/admin/config", body);
    }

    private Map<String, Object> call(String method, String path, Map<String, Object> body) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(
                            URI.create(properties.getProxy().getAdminUrl().replaceAll("/+$", "") + path))
                    .timeout(Duration.ofSeconds(10))
                    .header("X-Admin-Token", properties.getAdminToken())
                    .header("Content-Type", "application/json");
            if ("POST".equals(method)) {
                builder.POST(HttpRequest.BodyPublishers.ofString(
                        mapper.writeValueAsString(body == null ? Map.of() : body)));
            } else {
                builder.GET();
            }
            HttpResponse<String> response = client.send(builder.build(),
                    HttpResponse.BodyHandlers.ofString());
            Map<String, Object> parsed = response.body() == null || response.body().isBlank()
                    ? new LinkedHashMap<>()
                    : mapper.readValue(response.body(), new TypeReference<>() {
                    });
            if (response.statusCode() >= 400) {
                Map<String, Object> error = new LinkedHashMap<>();
                error.put("configured", false);
                error.put("error", "llm-proxy 返回 " + response.statusCode());
                return error;
            }
            return parsed;
        } catch (Exception e) {
            log.warn("llm-proxy admin call failed: {}", e.getMessage());
            Map<String, Object> error = new LinkedHashMap<>();
            error.put("configured", false);
            error.put("error", "无法连接 llm-proxy: " + e.getMessage());
            return error;
        }
    }
}
