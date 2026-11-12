package com.dsh.platform.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/**
 * A point-in-time snapshot of one analysis request: the workspace entries, the
 * derived SQL DAG and the conversation position when the request was sent.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "analysis_runs")
public class AnalysisRunEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "session_id", nullable = false)
    private UUID sessionId;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt = Instant.now();

    @Column(columnDefinition = "text")
    private String prompt;

    @Column(name = "workspace_json", nullable = false, columnDefinition = "text")
    private String workspaceJson;

    @Column(name = "sql_flow_json", nullable = false, columnDefinition = "text")
    private String sqlFlowJson;

    @Column(name = "event_seq", nullable = false)
    private long eventSeq;

    @Column(name = "file_count", nullable = false)
    private int fileCount;

    @Column(name = "table_count", nullable = false)
    private int tableCount;

    @Column(name = "job_count", nullable = false)
    private int jobCount;
}
