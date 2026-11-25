package com.dsh.platform.portal;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class PortalDtos {
    private PortalDtos() {
    }

    public record LlmCredentialView(
            boolean configured,
            String provider,
            String baseUrl,
            String model,
            String keyHint,
            Instant updatedAt
    ) {
        public static LlmCredentialView empty() {
            return new LlmCredentialView(false, null, null, null, null, null);
        }
    }

    public record LlmCredentialRequest(String provider, String baseUrl, String model, String apiKey) {
    }

    public record SshKeyView(
            UUID id,
            String name,
            String keyType,
            String fingerprint,
            String publicKey,
            Instant createdAt
    ) {
    }

    public record SshKeyRequest(String name, String publicKey) {
    }

    public record ArchiveCreateRequest(UUID workflowId, String name, String description) {
    }

    public record ArchiveSummary(
            UUID id,
            String name,
            String description,
            String targetTable,
            String sqlDialect,
            UUID workflowId,
            UUID sessionId,
            int pointCount,
            int assertionCount,
            int workspaceFileCount,
            Instant createdAt
    ) {
    }

    public record ArchivePage(
            List<ArchiveSummary> items,
            long total,
            int page,
            int size,
            int totalPages
    ) {
    }

    public record ArchiveDetail(ArchiveSummary summary, JsonNode snapshot) {
    }

    public record PlanRequest(
            UUID archiveId,
            String name,
            String cronExpression,
            String timezone,
            Boolean enabled,
            String notificationChannel,
            String notificationTarget
    ) {
    }

    public record PlanView(
            UUID id,
            UUID archiveId,
            String archiveName,
            String name,
            String cronExpression,
            String timezone,
            boolean enabled,
            String notificationChannel,
            String notificationTargetHint,
            Instant lastRunAt,
            Instant nextRunAt,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    public record RunView(
            UUID id,
            UUID planId,
            String planName,
            UUID archiveId,
            String archiveName,
            String status,
            String mode,
            String triggerType,
            int total,
            int passed,
            int blocked,
            int highRisk,
            JsonNode items,
            JsonNode workspaceChanges,
            String errorMessage,
            String notificationStatus,
            String notificationMessage,
            Instant createdAt,
            Instant startedAt,
            Instant finishedAt
    ) {
    }
}
