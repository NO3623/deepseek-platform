package com.dsh.platform.web;

import com.dsh.platform.auth.CurrentUser;
import com.dsh.platform.domain.WorkflowStage;
import com.dsh.platform.service.AuditService;
import com.dsh.platform.workflow.WorkflowDtos;
import com.dsh.platform.workflow.WorkflowService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/workflows")
@RequiredArgsConstructor
public class WorkflowController {

    private final WorkflowService workflowService;
    private final AuditService auditService;

    @PostMapping
    public ResponseEntity<WorkflowDtos.WorkflowSummary> create(
            @RequestBody WorkflowDtos.CreateRequest body, HttpServletRequest request) {
        WorkflowDtos.WorkflowSummary created = workflowService.create(CurrentUser.id(), body);
        auditService.log(CurrentUser.id(), "workflow.create", created.id().toString(),
                created.targetTable(), request);
        return ResponseEntity.created(URI.create("/api/workflows/" + created.id())).body(created);
    }

    @GetMapping
    public List<WorkflowDtos.WorkflowSummary> list(@RequestParam UUID sessionId) {
        return workflowService.list(CurrentUser.id(), sessionId);
    }

    @GetMapping("/{id}")
    public WorkflowDtos.Detail get(@PathVariable UUID id) {
        return workflowService.get(CurrentUser.id(), id);
    }

    @PostMapping("/{id}/stages/{stage}/run")
    public ResponseEntity<WorkflowDtos.StageRunView> runStage(
            @PathVariable UUID id,
            @PathVariable WorkflowStage stage,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            HttpServletRequest request) {
        WorkflowDtos.StageRunView run = workflowService.startStage(CurrentUser.id(), id, stage, idempotencyKey);
        auditService.log(CurrentUser.id(), "workflow.stage.start", run.id().toString(),
                stage.name(), request);
        return ResponseEntity.accepted().body(run);
    }

    @PostMapping("/{id}/artifacts/{artifactId}/approve")
    public WorkflowDtos.ArtifactView approve(@PathVariable UUID id, @PathVariable UUID artifactId,
                                              @RequestBody(required = false) WorkflowDtos.DecisionRequest body,
                                              HttpServletRequest request) {
        WorkflowDtos.ArtifactView artifact = workflowService.decide(CurrentUser.id(), id, artifactId, true, body);
        auditService.log(CurrentUser.id(), "workflow.artifact.approve", artifactId.toString(),
                artifact.contentHash(), request);
        return artifact;
    }

    @PostMapping("/{id}/artifacts/{artifactId}/reject")
    public WorkflowDtos.ArtifactView reject(@PathVariable UUID id, @PathVariable UUID artifactId,
                                             @RequestBody(required = false) WorkflowDtos.DecisionRequest body,
                                             HttpServletRequest request) {
        WorkflowDtos.ArtifactView artifact = workflowService.decide(CurrentUser.id(), id, artifactId, false, body);
        auditService.log(CurrentUser.id(), "workflow.artifact.reject", artifactId.toString(),
                artifact.contentHash(), request);
        return artifact;
    }

    @PostMapping("/{id}/artifacts/{artifactId}/revise")
    public WorkflowDtos.ArtifactView revise(@PathVariable UUID id, @PathVariable UUID artifactId,
                                             @RequestBody WorkflowDtos.RevisionRequest body,
                                             HttpServletRequest request) {
        WorkflowDtos.ArtifactView artifact = workflowService.revise(CurrentUser.id(), id, artifactId, body);
        auditService.log(CurrentUser.id(), "workflow.artifact.revise", artifact.id().toString(),
                artifact.contentHash(), request);
        return artifact;
    }
}
