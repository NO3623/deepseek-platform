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
@Table(name = "workflow_artifacts",
        uniqueConstraints = @UniqueConstraint(name = "uk_workflow_artifact_version",
                columnNames = {"workflow_run_id", "stage", "version"}),
        indexes = @Index(name = "idx_workflow_artifacts_run_stage",
                columnList = "workflow_run_id, stage, version"))
public class WorkflowArtifactEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workflow_run_id", nullable = false)
    private UUID workflowRunId;

    @Column(name = "stage_run_id", nullable = false)
    private UUID stageRunId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private WorkflowStage stage;

    @Column(name = "artifact_type", nullable = false, length = 64)
    private String artifactType;

    @Column(nullable = false)
    private int version;

    @Column(name = "schema_version", nullable = false)
    private int schemaVersion = 1;

    @Column(name = "content_json", nullable = false, columnDefinition = "text")
    private String contentJson;

    @Column(name = "content_hash", nullable = false, length = 64)
    private String contentHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "review_status", nullable = false, length = 32)
    private ArtifactReviewStatus reviewStatus = ArtifactReviewStatus.PENDING;

    @Column(name = "created_by", nullable = false, length = 16)
    private String createdBy = "AGENT";

    @Column(name = "supersedes_artifact_id")
    private UUID supersedesArtifactId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
