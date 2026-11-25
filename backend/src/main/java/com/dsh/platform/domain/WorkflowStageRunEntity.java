package com.dsh.platform.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "workflow_stage_runs",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_workflow_stage_attempt",
                        columnNames = {"workflow_run_id", "stage", "attempt"}),
                @UniqueConstraint(name = "uk_workflow_idempotency",
                        columnNames = {"workflow_run_id", "idempotency_key"})
        },
        indexes = @Index(name = "idx_workflow_stage_runs_stage_status",
                columnList = "workflow_run_id, stage, status"))
public class WorkflowStageRunEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workflow_run_id", nullable = false)
    private UUID workflowRunId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private WorkflowStage stage;

    @Column(nullable = false)
    private int attempt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private WorkflowStageStatus status = WorkflowStageStatus.QUEUED;

    @Column(name = "idempotency_key", nullable = false, length = 100)
    private String idempotencyKey;

    @Column(name = "input_json", nullable = false, columnDefinition = "text")
    private String inputJson = "{}";

    @Column(name = "output_json", columnDefinition = "text")
    private String outputJson;

    @Column(name = "error_code", length = 64)
    private String errorCode;

    @Column(name = "error_message", length = 500)
    private String errorMessage;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;
}
