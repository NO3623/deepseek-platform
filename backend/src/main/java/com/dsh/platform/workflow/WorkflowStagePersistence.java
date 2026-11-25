package com.dsh.platform.workflow;

import com.dsh.platform.domain.*;
import com.dsh.platform.repo.WorkflowArtifactRepository;
import com.dsh.platform.repo.WorkflowRunRepository;
import com.dsh.platform.repo.WorkflowStageRunRepository;
import com.dsh.platform.ws.WsHub;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class WorkflowStagePersistence {

    private final WorkflowRunRepository workflowRepository;
    private final WorkflowStageRunRepository stageRunRepository;
    private final WorkflowArtifactRepository artifactRepository;
    private final ObjectMapper mapper;
    private final WsHub wsHub;

    @Transactional
    public void markRunning(UUID stageRunId) {
        WorkflowStageRunEntity stageRun = stageRunRepository.findById(stageRunId).orElse(null);
        if (stageRun == null || stageRun.getStatus() != WorkflowStageStatus.QUEUED) {
            return;
        }
        stageRun.setStatus(WorkflowStageStatus.RUNNING);
        stageRun.setStartedAt(Instant.now());
        stageRunRepository.save(stageRun);
        publish(stageRun.getWorkflowRunId(), stageRun.getStage(), stageRun.getStatus());
    }

    @Transactional
    public void complete(UUID stageRunId, JsonNode content) {
        WorkflowStageRunEntity stageRun = stageRunRepository.findById(stageRunId)
                .orElseThrow(() -> new IllegalStateException("Workflow stage run disappeared"));
        WorkflowRunEntity workflow = workflowRepository.findById(stageRun.getWorkflowRunId())
                .orElseThrow(() -> new IllegalStateException("Workflow disappeared"));

        int version = artifactRepository.countByWorkflowRunIdAndStage(workflow.getId(), stageRun.getStage()) + 1;
        WorkflowArtifactEntity artifact = new WorkflowArtifactEntity();
        artifact.setWorkflowRunId(workflow.getId());
        artifact.setStageRunId(stageRun.getId());
        artifact.setStage(stageRun.getStage());
        artifact.setArtifactType(stageRun.getStage() == WorkflowStage.TEST_POINTS
                ? "TEST_POINTS_DRAFT" : "ASSERTIONS_DRAFT");
        artifact.setVersion(version);
        artifact.setSchemaVersion(1);
        artifact.setContentJson(writeJson(content));
        artifact.setContentHash(sha256(artifact.getContentJson()));
        artifact.setReviewStatus(ArtifactReviewStatus.PENDING);
        artifact.setCreatedBy("AGENT");

        supersedeArtifacts(workflow.getId(), stageRun.getStage());
        if (stageRun.getStage() == WorkflowStage.TEST_POINTS) {
            supersedeArtifacts(workflow.getId(), WorkflowStage.ASSERTIONS);
        }
        artifactRepository.save(artifact);

        stageRun.setOutputJson(artifact.getContentJson());
        stageRun.setStatus(WorkflowStageStatus.SUCCEEDED);
        stageRun.setFinishedAt(Instant.now());
        stageRunRepository.save(stageRun);

        workflow.setCurrentStage(stageRun.getStage());
        workflow.setStatus(WorkflowStatus.WAITING_REVIEW);
        workflowRepository.save(workflow);
        publish(workflow.getId(), stageRun.getStage(), stageRun.getStatus());
    }

    @Transactional
    public void fail(UUID stageRunId, String code, String safeMessage) {
        WorkflowStageRunEntity stageRun = stageRunRepository.findById(stageRunId).orElse(null);
        if (stageRun == null || stageRun.getStatus() == WorkflowStageStatus.SUCCEEDED) {
            return;
        }
        stageRun.setStatus(WorkflowStageStatus.FAILED);
        stageRun.setErrorCode(code);
        stageRun.setErrorMessage(safeMessage);
        stageRun.setFinishedAt(Instant.now());
        stageRunRepository.save(stageRun);
        workflowRepository.findById(stageRun.getWorkflowRunId()).ifPresent(workflow -> {
            workflow.setCurrentStage(stageRun.getStage());
            workflow.setStatus(WorkflowStatus.FAILED);
            workflowRepository.save(workflow);
        });
        publish(stageRun.getWorkflowRunId(), stageRun.getStage(), stageRun.getStatus());
    }

    private void supersedeArtifacts(UUID workflowId, WorkflowStage stage) {
        artifactRepository.updateReviewStatusForStage(
                workflowId, stage, ArtifactReviewStatus.SUPERSEDED);
    }

    private String writeJson(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot serialize workflow artifact", e);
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

    private void publish(UUID workflowId, WorkflowStage stage, WorkflowStageStatus status) {
        Map<String, Object> frame = new LinkedHashMap<>();
        frame.put("type", "workflow.stage");
        frame.put("workflowId", workflowId);
        frame.put("stage", stage);
        frame.put("status", status);
        workflowRepository.findById(workflowId)
                .ifPresent(workflow -> wsHub.broadcast(workflow.getSessionId(), frame));
    }
}
