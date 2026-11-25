package com.dsh.platform.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/**
 * An immutable snapshot of approved test points and assertions, used as the baseline for
 * regression plans. Later workflow revisions never mutate an archive.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "test_archives",
        uniqueConstraints = @UniqueConstraint(name = "uk_test_archive_name", columnNames = {"user_id", "name"}),
        indexes = @Index(name = "idx_test_archives_user", columnList = "user_id, created_at"))
public class TestArchiveEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "workflow_run_id", nullable = false)
    private UUID workflowRunId;

    @Column(name = "session_id", nullable = false)
    private UUID sessionId;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false, columnDefinition = "text")
    private String description = "";

    @Column(name = "target_table", length = 255)
    private String targetTable;

    @Column(name = "target_fields_json", nullable = false, columnDefinition = "text")
    private String targetFieldsJson = "[]";

    @Column(name = "sql_dialect", nullable = false, length = 32)
    private String sqlDialect = "hive";

    @Column(name = "points_artifact_id", nullable = false)
    private UUID pointsArtifactId;

    @Column(name = "points_version", nullable = false)
    private int pointsVersion;

    @Column(name = "points_hash", nullable = false, length = 64)
    private String pointsHash;

    @Column(name = "assertions_artifact_id", nullable = false)
    private UUID assertionsArtifactId;

    @Column(name = "assertions_version", nullable = false)
    private int assertionsVersion;

    @Column(name = "assertions_hash", nullable = false, length = 64)
    private String assertionsHash;

    @Column(name = "point_count", nullable = false)
    private int pointCount;

    @Column(name = "assertion_count", nullable = false)
    private int assertionCount;

    @Column(name = "workspace_file_count", nullable = false)
    private int workspaceFileCount;

    @Column(name = "snapshot_json", nullable = false, columnDefinition = "text")
    private String snapshotJson;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
