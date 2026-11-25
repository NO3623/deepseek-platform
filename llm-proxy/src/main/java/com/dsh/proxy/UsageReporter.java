package com.dsh.proxy;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

/** Reports token counts to the platform without retaining prompt or completion content. */
@Slf4j
@Component
public class UsageReporter {

    private final String adminToken;
    private final URI endpoint;
    private final ObjectMapper mapper;
    private final HttpClient client;

    public UsageReporter(@Value("${proxy.admin-token:}") String adminToken,
                         @Value("${proxy.backend-url:http://backend:8080}") String backendUrl,
                         ObjectMapper mapper) {
        this.adminToken = adminToken == null ? "" : adminToken;
        this.endpoint = URI.create(backendUrl.replaceAll("/+$", "") + "/api/admin/usage");
        this.mapper = mapper;
        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(1))
                .build();
    }

    public void report(UUID requestId, UUID userId, UsageTracker.Usage usage) {
        if (usage == null || adminToken.isBlank()) return;
        try {
            byte[] payload = mapper.writeValueAsBytes(Map.of(
                    "requestId", requestId,
                    "userId", userId,
                    "inputTokens", usage.inputTokens(),
                    "outputTokens", usage.outputTokens(),
                    "cacheReadInputTokens", usage.cacheReadInputTokens(),
                    "cacheCreationInputTokens", usage.cacheCreationInputTokens()
            ));
            HttpRequest request = HttpRequest.newBuilder(endpoint)
                    .timeout(Duration.ofSeconds(2))
                    .header("Content-Type", "application/json")
                    .header("X-Admin-Token", adminToken)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(payload))
                    .build();
            client.sendAsync(request, HttpResponse.BodyHandlers.discarding())
                    .whenComplete((response, error) -> {
                        if (error != null || response == null || response.statusCode() >= 400) {
                            log.warn("Could not persist token usage for user {} (request {})",
                                    userId, requestId);
                        }
                    });
        } catch (Exception e) {
            log.warn("Could not create token usage report for user {} (request {})", userId, requestId);
        }
    }
}
