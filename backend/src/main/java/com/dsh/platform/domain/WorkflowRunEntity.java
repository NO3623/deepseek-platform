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
@Table(name = "workflow_runs", indexes = {
        @Index(name = "idx_workflow_runs_user_updated", columnList = "user_id, updated_at"),
        @Index(name = "idx_workflow_runs_session", columnList = "session_id")
})
public class WorkflowRunEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "session_id", nullable = false)
    private UUID sessionId;

    @Column(name = "target_table", length = 255)
    private String targetTable;

    @Column(name = "target_fields_json", nullable = false, columnDefinition = "text")
    private String targetFieldsJson = "[]";

    @Column(nullable = false, length = 32)
    private String sqlDialect = "hive";

    @Column(nullable = false, columnDefinition = "text")
    private String description = "";

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private WorkflowStatus status = WorkflowStatus.DRAFT;

    @Enumerated(EnumType.STRING)
    @Column(name = "current_stage", length = 32)
    private WorkflowStage currentStage;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @PreUpdate
    void touch() {
        updatedAt = Instant.now();
    }
}
