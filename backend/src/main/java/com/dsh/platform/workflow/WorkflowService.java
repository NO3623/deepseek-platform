package com.dsh.platform.workflow;

import com.dsh.platform.common.ApiException;
import com.dsh.platform.domain.*;
import com.dsh.platform.repo.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.RejectedExecutionException;

@Service
@RequiredArgsConstructor
public class WorkflowService {

    private static final Set<String> SUPPORTED_DIALECTS = Set.of("hive", "spark", "generic");

    private final WorkflowRunRepository workflowRepository;
    private final WorkflowStageRunRepository stageRunRepository;
    private final WorkflowArtifactRepository artifactRepository;
    private final WorkflowDecisionRepository decisionRepository;
    private final SessionRepository sessionRepository;
    private final ObjectMapper mapper;
    private final WorkflowStageRunner stageRunner;
    @Qualifier("workflowTaskExecutor")
    private final TaskExecutor taskExecutor;

    @Transactional
    public WorkflowDtos.WorkflowSummary create(UUID userId, WorkflowDtos.CreateRequest request) {
        if (request == null || request.sessionId() == null) {
            throw ApiException.badRequest("sessionId 必填");
        }
        sessionRepository.findByIdAndUserId(request.sessionId(), userId)
                .orElseThrow(() -> ApiException.notFound("会话不存在"));

        String targetTable = trimToNull(request.targetTable());
        if (targetTable != null && targetTable.length() > 255) {
            throw ApiException.badRequest("目标表名不能超过 255 个字符");
        }
        List<String> fields = request.targetFields() == null ? List.of() : request.targetFields().stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .distinct()
                .toList();
        if (fields.size() > 100 || fields.stream().anyMatch(field -> field.length() > 255)) {
            throw ApiException.badRequest("目标字段最多 100 个，每个字段不能超过 255 个字符");
        }
        String dialect = request.sqlDialect() == null ? "hive" : request.sqlDialect().trim().toLowerCase(Locale.ROOT);
        if (!SUPPORTED_DIALECTS.contains(dialect)) {
            throw ApiException.badRequest("当前支持 hive、spark、generic 方言");
        }
        String description = request.description() == null ? "" : request.description().trim();
        if (description.length() > 20_000) {
            throw ApiException.badRequest("工作流描述不能超过 20000 个字符");
        }

        WorkflowRunEntity workflow = new WorkflowRunEntity();
        workflow.setUserId(userId);
        workflow.setSessionId(request.sessionId());
        workflow.setTargetTable(targetTable);
        workflow.setTargetFieldsJson(writeJson(fields));
        workflow.setSqlDialect(dialect);
        workflow.setDescription(description);
        workflow.setStatus(WorkflowStatus.DRAFT);
        workflow.setCreatedAt(Instant.now());
        workflow.setUpdatedAt(Instant.now());
        return summary(workflowRepository.save(workflow));
    }

    @Transactional(readOnly = true)
    public List<WorkflowDtos.WorkflowSummary> list(UUID userId, UUID sessionId) {
        if (sessionId == null) throw ApiException.badRequest("sessionId 必填");
        sessionRepository.findByIdAndUserId(sessionId, userId)
                .orElseThrow(() -> ApiException.notFound("会话不存在"));
        return workflowRepository.findTop50ByUserIdAndSessionIdOrderByUpdatedAtDesc(userId, sessionId)
                .stream().map(this::summary).toList();
    }

    @Transactional(readOnly = true)
    public WorkflowDtos.Detail get(UUID userId, UUID workflowId) {
        WorkflowRunEntity workflow = requireWorkflow(userId, workflowId);
        List<WorkflowDtos.StageRunView> runs = stageRunRepository
                .findTop100ByWorkflowRunIdOrderByCreatedAtAsc(workflowId).stream()
                .map(WorkflowDtos.StageRunView::of).toList();
        List<WorkflowDtos.ArtifactView> artifacts = artifactRepository
                .findTop100ByWorkflowRunIdOrderByCreatedAtAsc(workflowId).stream()
                .map(this::artifactView).toList();
        return new WorkflowDtos.Detail(summary(workflow), runs, artifacts);
    }

    @Transactional
    public WorkflowDtos.StageRunView startStage(UUID userId, UUID workflowId,
                                                 WorkflowStage stage, String requestedKey) {
        if (stage == null) throw ApiException.badRequest("工作流阶段无效");
        WorkflowRunEntity workflow = requireWorkflow(userId, workflowId);
        String key = requestedKey == null || requestedKey.isBlank()
                ? UUID.randomUUID().toString() : requestedKey.trim();
        if (key.length() > 100) throw ApiException.badRequest("Idempotency-Key 不能超过 100 个字符");

        Optional<WorkflowStageRunEntity> existing = stageRunRepository
                .findByWorkflowRunIdAndIdempotencyKey(workflowId, key);
        if (existing.isPresent()) {
            if (existing.get().getStage() != stage) {
                throw new ApiException(org.springframework.http.HttpStatus.CONFLICT,
                        "idempotency_conflict", "该 Idempotency-Key 已用于其他阶段");
            }
            return WorkflowDtos.StageRunView.of(existing.get());
        }

        boolean active = stageRunRepository.findTop100ByWorkflowRunIdOrderByCreatedAtAsc(workflowId).stream()
                .anyMatch(run -> run.getStatus() == WorkflowStageStatus.QUEUED
                        || run.getStatus() == WorkflowStageStatus.RUNNING);
        if (active) throw new ApiException(org.springframework.http.HttpStatus.CONFLICT,
                "stage_already_running", "该工作流已有阶段正在运行");

        WorkflowArtifactEntity points = latestArtifact(workflowId, WorkflowStage.TEST_POINTS);
        WorkflowArtifactEntity assertions = latestArtifact(workflowId, WorkflowStage.ASSERTIONS);
        if (!WorkflowPolicy.canStart(workflow, stage, points, assertions)) {
            throw new ApiException(org.springframework.http.HttpStatus.CONFLICT,
                    "invalid_stage_transition", stage == WorkflowStage.ASSERTIONS
                    ? "请先完成并确认测试要点" : "当前工作流状态不允许启动该阶段");
        }

        int attempt = stageRunRepository.countByWorkflowRunIdAndStage(workflowId, stage) + 1;
        WorkflowStageRunEntity stageRun = new WorkflowStageRunEntity();
        stageRun.setWorkflowRunId(workflowId);
        stageRun.setStage(stage);
        stageRun.setAttempt(attempt);
        stageRun.setStatus(WorkflowStageStatus.QUEUED);
        stageRun.setIdempotencyKey(key);
        stageRun.setInputJson("{}");
        stageRun = stageRunRepository.save(stageRun);

        workflow.setStatus(WorkflowStatus.RUNNING);
        workflow.setCurrentStage(stage);
        workflowRepository.save(workflow);

        UUID stageRunId = stageRun.getId();
        Runnable submit = () -> {
            try {
                taskExecutor.execute(() -> stageRunner.execute(stageRunId));
            } catch (RejectedExecutionException e) {
                stageRunner.failScheduling(stageRunId);
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    submit.run();
                }
            });
        } else {
            submit.run();
        }
        return WorkflowDtos.StageRunView.of(stageRun);
    }

    @Transactional
    public WorkflowDtos.ArtifactView decide(UUID userId, UUID workflowId, UUID artifactId,
                                             boolean approve, WorkflowDtos.DecisionRequest request) {
        WorkflowRunEntity workflow = requireWorkflow(userId, workflowId);
        WorkflowArtifactEntity artifact = artifactRepository.findByIdAndWorkflowRunId(artifactId, workflowId)
                .orElseThrow(() -> ApiException.notFound("产物不存在"));
        requireLatest(workflowId, artifact);
        if (artifact.getReviewStatus() != ArtifactReviewStatus.PENDING) {
            throw new ApiException(org.springframework.http.HttpStatus.CONFLICT,
                    "artifact_stale", "该产物已处理或已被新版本替代");
        }
        if (approve && artifact.getStage() == WorkflowStage.TEST_POINTS) {
            try {
                WorkflowOutputValidator.validateTestPointsForApproval(mapper.readTree(artifact.getContentJson()));
            } catch (Exception e) {
                if (e instanceof ApiException apiException) throw apiException;
                throw new IllegalStateException("Cannot validate test point approvals", e);
            }
        }
        String rationale = request == null || request.rationale() == null ? "" : request.rationale().trim();
        if (rationale.length() > 1000) throw ApiException.badRequest("审批说明不能超过 1000 个字符");

        WorkflowDecisionEntity decision = new WorkflowDecisionEntity();
        decision.setWorkflowRunId(workflowId);
        decision.setArtifactId(artifactId);
        decision.setUserId(userId);
        decision.setDecision(approve ? "APPROVE" : "REJECT");
        decision.setArtifactHash(artifact.getContentHash());
        decision.setRationale(rationale);
        decisionRepository.save(decision);

        artifact.setReviewStatus(approve ? ArtifactReviewStatus.APPROVED : ArtifactReviewStatus.REJECTED);
        artifactRepository.save(artifact);
        workflow.setCurrentStage(artifact.getStage());
        workflow.setStatus(approve ? WorkflowStatus.READY : WorkflowStatus.NEEDS_REVISION);
        workflowRepository.save(workflow);
        return artifactView(artifact);
    }

    @Transactional
    public WorkflowDtos.ArtifactView revise(UUID userId, UUID workflowId, UUID artifactId,
                                             WorkflowDtos.RevisionRequest request) {
        WorkflowRunEntity workflow = requireWorkflow(userId, workflowId);
        WorkflowArtifactEntity previous = artifactRepository.findByIdAndWorkflowRunId(artifactId, workflowId)
                .orElseThrow(() -> ApiException.notFound("产物不存在"));
        requireLatest(workflowId, previous);
        if (previous.getReviewStatus() != ArtifactReviewStatus.PENDING
                && previous.getReviewStatus() != ArtifactReviewStatus.REJECTED) {
            throw new ApiException(org.springframework.http.HttpStatus.CONFLICT,
                    "artifact_stale", "只有待审或已驳回的最新产物可以修订");
        }
        if (request == null || request.content() == null) {
            throw ApiException.badRequest("修订内容不能为空");
        }
        WorkflowOutputValidator.validate(previous.getStage(), request.content());
        if (previous.getStage() == WorkflowStage.ASSERTIONS) {
            WorkflowArtifactEntity pointsArtifact = latestArtifact(workflowId, WorkflowStage.TEST_POINTS);
            if (pointsArtifact == null || pointsArtifact.getReviewStatus() != ArtifactReviewStatus.APPROVED) {
                throw new ApiException(org.springframework.http.HttpStatus.CONFLICT,
                        "artifact_stale", "测试要点未确认，不能修订断言");
            }
            try {
                WorkflowOutputValidator.validateAssertionReferences(request.content(),
                        mapper.readTree(pointsArtifact.getContentJson()));
            } catch (Exception e) {
                if (e instanceof ApiException apiException) throw apiException;
                throw new IllegalStateException("Cannot validate assertion references", e);
            }
        }
        String rationale = request.rationale() == null ? "" : request.rationale().trim();
        if (rationale.length() > 1000) throw ApiException.badRequest("修订说明不能超过 1000 个字符");

        WorkflowDecisionEntity revision = new WorkflowDecisionEntity();
        revision.setWorkflowRunId(workflowId);
        revision.setArtifactId(previous.getId());
        revision.setUserId(userId);
        revision.setDecision("REVISE");
        revision.setArtifactHash(previous.getContentHash());
        revision.setRationale(rationale);
        decisionRepository.save(revision);
        previous.setReviewStatus(ArtifactReviewStatus.SUPERSEDED);
        artifactRepository.save(previous);
        if (previous.getStage() == WorkflowStage.TEST_POINTS) {
            artifactRepository.updateReviewStatusForStage(
                    workflowId, WorkflowStage.ASSERTIONS, ArtifactReviewStatus.SUPERSEDED);
        }

        WorkflowArtifactEntity revised = new WorkflowArtifactEntity();
        revised.setWorkflowRunId(workflowId);
        revised.setStageRunId(previous.getStageRunId());
        revised.setStage(previous.getStage());
        revised.setArtifactType(previous.getArtifactType());
        revised.setVersion(artifactRepository.countByWorkflowRunIdAndStage(workflowId, previous.getStage()) + 1);
        revised.setSchemaVersion(1);
        revised.setContentJson(writeJson(request.content()));
        revised.setContentHash(sha256(revised.getContentJson()));
        revised.setReviewStatus(ArtifactReviewStatus.PENDING);
        revised.setCreatedBy("USER");
        revised.setSupersedesArtifactId(previous.getId());
        revised = artifactRepository.save(revised);

        workflow.setCurrentStage(revised.getStage());
        workflow.setStatus(WorkflowStatus.WAITING_REVIEW);
        workflowRepository.save(workflow);
        return artifactView(revised);
    }

    @Transactional(readOnly = true)
    public WorkflowRunEntity requireWorkflow(UUID userId, UUID workflowId) {
        return workflowRepository.findByIdAndUserId(workflowId, userId)
                .orElseThrow(() -> ApiException.notFound("工作流不存在"));
    }

    private WorkflowArtifactEntity latestArtifact(UUID workflowId, WorkflowStage stage) {
        return artifactRepository.findTop20ByWorkflowRunIdAndStageOrderByVersionDesc(workflowId, stage)
                .stream().findFirst().orElse(null);
    }

    private void requireLatest(UUID workflowId, WorkflowArtifactEntity artifact) {
        WorkflowArtifactEntity latest = latestArtifact(workflowId, artifact.getStage());
        if (latest == null || !latest.getId().equals(artifact.getId())) {
            throw new ApiException(org.springframework.http.HttpStatus.CONFLICT,
                    "artifact_stale", "只能处理最新版本的产物");
        }
    }

    private WorkflowDtos.WorkflowSummary summary(WorkflowRunEntity workflow) {
        try {
            List<String> fields = mapper.readValue(workflow.getTargetFieldsJson(),
                    mapper.getTypeFactory().constructCollectionType(List.class, String.class));
            return WorkflowDtos.WorkflowSummary.of(workflow, fields);
        } catch (Exception e) {
            return WorkflowDtos.WorkflowSummary.of(workflow, List.of());
        }
    }

    private WorkflowDtos.ArtifactView artifactView(WorkflowArtifactEntity artifact) {
        try {
            return new WorkflowDtos.ArtifactView(artifact.getId(), artifact.getStageRunId(), artifact.getStage(),
                    artifact.getArtifactType(), artifact.getVersion(), artifact.getSchemaVersion(),
                    artifact.getContentHash(), artifact.getReviewStatus(), artifact.getCreatedBy(),
                    artifact.getSupersedesArtifactId(), artifact.getCreatedAt(),
                    mapper.readTree(artifact.getContentJson()));
        } catch (Exception e) {
            throw new IllegalStateException("Stored workflow artifact is invalid", e);
        }
    }

    private String writeJson(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot serialize workflow data", e);
        }
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("Cannot hash workflow artifact", e);
        }
    }

    private String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
