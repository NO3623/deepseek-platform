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
@Table(name = "approvals")
public class ApprovalEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "session_id", nullable = false)
    private UUID sessionId;

    /** JSON-RPC request id, echoed back with the decision. */
    @Column(name = "request_id", nullable = false, length = 80)
    private String requestId;

    @Column(nullable = false, length = 40)
    private String kind;

    @Column(nullable = false, columnDefinition = "text")
    private String payload;

    @Column(length = 40)
    private String decision;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
