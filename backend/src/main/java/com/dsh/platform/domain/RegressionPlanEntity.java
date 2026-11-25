package com.dsh.platform.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** A regression schedule bound to an archived baseline. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "regression_plans",
        uniqueConstraints = @UniqueConstraint(name = "uk_regression_plan_name", columnNames = {"user_id", "name"}),
        indexes = {
                @Index(name = "idx_regression_plans_user", columnList = "user_id, created_at"),
                @Index(name = "idx_regression_plans_archive", columnList = "archive_id")
        })
public class RegressionPlanEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "archive_id", nullable = false)
    private UUID archiveId;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(name = "cron_expression", length = 120)
    private String cronExpression;

    @Column(nullable = false, length = 64)
    private String timezone = "Asia/Shanghai";

    @Column(nullable = false)
    private boolean enabled = true;

    @Column(name = "notification_channel", nullable = false, length = 24)
    private String notificationChannel = "NONE";

    @Column(name = "notification_target_cipher", columnDefinition = "text")
    private String notificationTargetCipher;

    @Column(name = "notification_target_hint", length = 200)
    private String notificationTargetHint;

    @Column(name = "last_run_at")
    private Instant lastRunAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @PreUpdate
    void touch() {
        updatedAt = Instant.now();
    }
}
