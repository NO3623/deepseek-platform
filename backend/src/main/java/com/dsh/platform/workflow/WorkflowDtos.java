package com.dsh.platform.workflow;

import com.dsh.platform.domain.*;
import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class WorkflowDtos {
    private WorkflowDtos() {
    }

    public record CreateRequest(
            UUID sessionId,
            String targetTable,
            List<String> targetFields,
            String sqlDialect,
            String description
    ) {
    }

    public record DecisionRequest(String rationale) {
    }

    public record RevisionRequest(JsonNode content, String rationale) {
    }

    public record WorkflowSummary(
            UUID id,
            UUID sessionId,
            String targetTable,
            List<String> targetFields,
            String sqlDialect,
            String description,
            WorkflowStatus status,
            WorkflowStage currentStage,
            long version,
            Instant createdAt,
            Instant updatedAt
    ) {
        public static WorkflowSummary of(WorkflowRunEntity entity, List<String> targetFields) {
            return new WorkflowSummary(entity.getId(), entity.getSessionId(), entity.getTargetTable(),
                    targetFields, entity.getSqlDialect(), entity.getDescription(), entity.getStatus(),
                    entity.getCurrentStage(), entity.getVersion(), entity.getCreatedAt(), entity.getUpdatedAt());
        }
    }

    public record StageRunView(
            UUID id,
            WorkflowStage stage,
            int attempt,
            WorkflowStageStatus status,
            String errorCode,
            String errorMessage,
            Instant createdAt,
            Instant startedAt,
            Instant finishedAt
    ) {
        public static StageRunView of(WorkflowStageRunEntity entity) {
            return new StageRunView(entity.getId(), entity.getStage(), entity.getAttempt(), entity.getStatus(),
                    entity.getErrorCode(), entity.getErrorMessage(), entity.getCreatedAt(),
                    entity.getStartedAt(), entity.getFinishedAt());
        }
    }

    public record ArtifactView(
            UUID id,
            UUID stageRunId,
            WorkflowStage stage,
            String artifactType,
            int version,
            int schemaVersion,
            String contentHash,
            ArtifactReviewStatus reviewStatus,
            String createdBy,
            UUID supersedesArtifactId,
            Instant createdAt,
            JsonNode content
    ) {
    }

    public record Detail(
            WorkflowSummary workflow,
            List<StageRunView> stageRuns,
            List<ArtifactView> artifacts
    ) {
    }
}
