package com.dsh.platform.portal;

import com.dsh.platform.config.PlatformProperties;
import com.dsh.platform.domain.RegressionPlanEntity;
import com.dsh.platform.domain.RegressionRunEntity;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;

@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationSender {

    private static final int MAX_MESSAGE = 500;

    private final PlatformProperties properties;
    private final SecretCipher cipher;
    private final ObjectMapper mapper;
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    public record Delivery(String status, String message) {
    }

    public Delivery send(RegressionPlanEntity plan, RegressionRunEntity run) {
        String channel = plan.getNotificationChannel() == null
                ? NotificationTargets.CHANNEL_NONE
                : plan.getNotificationChannel().toUpperCase(Locale.ROOT);
        if (NotificationTargets.CHANNEL_NONE.equals(channel)) {
            return new Delivery("SKIPPED", "未配置通知方式");
        }
        if (NotificationTargets.CHANNEL_EMAIL.equals(channel)) {
            return new Delivery("NOT_CONFIGURED", "邮件通道尚未配置 SMTP，通知未发送");
        }
        if (!NotificationTargets.CHANNEL_WEBHOOK.equals(channel)) {
            return new Delivery("FAILED", "未知的通知方式");
        }
        try {
            String target = cipher.decrypt(plan.getNotificationTargetCipher());
            NotificationTargets.validateWebhook(target, properties.getRegression().isAllowPrivateWebhooks());
            ObjectNode payload = mapper.createObjectNode();
            payload.put("type", "regression.run");
            payload.put("planId", plan.getId().toString());
            payload.put("planName", plan.getName());
            payload.put("runId", run.getId().toString());
            payload.put("status", run.getStatus());
            payload.put("mode", run.getMode());
            payload.put("triggerType", run.getTriggerType());
            payload.put("archiveId", run.getArchiveId().toString());
            if (run.getFinishedAt() != null) {
                payload.put("finishedAt", run.getFinishedAt().toString());
            }
            if (run.getSummaryJson() != null) {
                JsonNode summary = mapper.readTree(run.getSummaryJson());
                payload.set("summary", summary);
            }
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(java.net.URI.create(target))
                    .timeout(Duration.ofSeconds(5))
                    .header("Content-Type", "application/json")
                    .header("User-Agent", "dsh-platform-regression/1.0")
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(payload)))
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                return new Delivery("DELIVERED", "HTTP " + response.statusCode());
            }
            return new Delivery("FAILED", "HTTP " + response.statusCode());
        } catch (Exception e) {
            log.warn("Regression notification failed for run {}: {}", run.getId(), e.getMessage());
            return new Delivery("FAILED", safeMessage(e));
        }
    }

    private String safeMessage(Exception e) {
        String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        return message.length() > MAX_MESSAGE ? message.substring(0, MAX_MESSAGE) : message;
    }
}
