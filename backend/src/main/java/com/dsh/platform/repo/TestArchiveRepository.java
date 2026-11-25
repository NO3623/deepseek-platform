package com.dsh.platform.repo;

import com.dsh.platform.domain.TestArchiveEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TestArchiveRepository extends JpaRepository<TestArchiveEntity, UUID> {
    List<TestArchiveEntity> findByUserIdOrderByCreatedAtDesc(UUID userId);

    List<TestArchiveEntity> findByUserIdAndWorkflowRunIdOrderByCreatedAtDesc(UUID userId, UUID workflowRunId);

    Optional<TestArchiveEntity> findByIdAndUserId(UUID id, UUID userId);

    boolean existsByUserIdAndName(UUID userId, String name);

    @Query("""
            select a from TestArchiveEntity a
            where a.userId = :userId
              and (:workflowId is null or a.workflowRunId = :workflowId)
              and (
                lower(a.name) like lower(concat('%', :q, '%'))
                or lower(coalesce(a.targetTable, '')) like lower(concat('%', :q, '%'))
              )
            """)
    Page<TestArchiveEntity> search(@Param("userId") UUID userId,
                                   @Param("workflowId") UUID workflowId,
                                   @Param("q") String q,
                                   Pageable pageable);
}
