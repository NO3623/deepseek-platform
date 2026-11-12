package com.dsh.platform.repo;

import com.dsh.platform.domain.ApprovalEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ApprovalRepository extends JpaRepository<ApprovalEntity, UUID> {
    List<ApprovalEntity> findBySessionIdOrderByCreatedAtDesc(UUID sessionId);

    Optional<ApprovalEntity> findFirstBySessionIdAndRequestIdAndDecisionIsNull(UUID sessionId, String requestId);
}
