package com.dsh.platform.repo;

import com.dsh.platform.domain.TestArchiveEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TestArchiveRepository extends JpaRepository<TestArchiveEntity, UUID> {
    List<TestArchiveEntity> findByUserIdOrderByCreatedAtDesc(UUID userId);

    List<TestArchiveEntity> findByUserIdAndWorkflowRunIdOrderByCreatedAtDesc(UUID userId, UUID workflowRunId);

    Optional<TestArchiveEntity> findByIdAndUserId(UUID id, UUID userId);

    boolean existsByUserIdAndName(UUID userId, String name);
}
