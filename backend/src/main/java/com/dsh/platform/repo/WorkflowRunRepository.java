package com.dsh.platform.repo;

import com.dsh.platform.domain.WorkflowRunEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WorkflowRunRepository extends JpaRepository<WorkflowRunEntity, UUID> {
    Optional<WorkflowRunEntity> findByIdAndUserId(UUID id, UUID userId);

    List<WorkflowRunEntity> findTop50ByUserIdAndSessionIdOrderByUpdatedAtDesc(UUID userId, UUID sessionId);
}
