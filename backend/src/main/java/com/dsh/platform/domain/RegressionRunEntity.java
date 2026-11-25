package com.dsh.platform.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** One execution of a regression plan. History is append-only. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "regression_runs",
        indexes = {
                @Index(name = "idx_regression_runs_plan", columnList = "plan_id, created_at"),
                @Index(name = "idx_regression_runs_user", columnList = "user_id, created_at")
        })
public class RegressionRunEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "plan_id", nullable = false)
    private UUID planId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "archive_id", nullable = false)
    private UUID archiveId;

    /** QUEUED | RUNNING | SUCCEEDED | FAILED | CANCELLED */
    @Column(nullable = false, length = 24)
    private String status = "QUEUED";

    /** DRY_RUN until the sandbox executor is connected. */
    @Column(nullable = false, length = 16)
    private String mode = "DRY_RUN";

    /** MANUAL | SCHEDULE */
    @Column(name = "trigger_type", nullable = false, length = 16)
    private String triggerType = "MANUAL";

    @Column(name = "summary_json", columnDefinition = "text")
    private String summaryJson;

    @Column(name = "error_message", length = 500)
    private String errorMessage;

    @Column(name = "notification_status", length = 24)
    private String notificationStatus;

    @Column(name = "notification_message", length = 500)
    private String notificationMessage;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;
}
