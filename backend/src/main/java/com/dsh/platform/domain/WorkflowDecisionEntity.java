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
@Table(name = "workflow_decisions", indexes = @Index(name = "idx_workflow_decisions_artifact",
        columnList = "artifact_id, created_at"))
public class WorkflowDecisionEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workflow_run_id", nullable = false)
    private UUID workflowRunId;

    @Column(name = "artifact_id", nullable = false)
    private UUID artifactId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(nullable = false, length = 16)
    private String decision;

    @Column(name = "artifact_hash", nullable = false, length = 64)
    private String artifactHash;

    @Column(length = 1000)
    private String rationale = "";

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
