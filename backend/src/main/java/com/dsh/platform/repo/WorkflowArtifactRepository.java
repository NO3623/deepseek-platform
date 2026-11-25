package com.dsh.platform.repo;

import com.dsh.platform.domain.WorkflowArtifactEntity;
import com.dsh.platform.domain.WorkflowStage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WorkflowArtifactRepository extends JpaRepository<WorkflowArtifactEntity, UUID> {
    List<WorkflowArtifactEntity> findTop100ByWorkflowRunIdOrderByCreatedAtAsc(UUID workflowRunId);

    List<WorkflowArtifactEntity> findTop20ByWorkflowRunIdAndStageOrderByVersionDesc(
            UUID workflowRunId, WorkflowStage stage);

    Optional<WorkflowArtifactEntity> findByIdAndWorkflowRunId(UUID id, UUID workflowRunId);

    int countByWorkflowRunIdAndStage(UUID workflowRunId, WorkflowStage stage);

    @Modifying
    @Transactional
    @Query("update WorkflowArtifactEntity a set a.reviewStatus = :status "
            + "where a.workflowRunId = :workflowRunId and a.stage = :stage")
    int updateReviewStatusForStage(@Param("workflowRunId") UUID workflowRunId,
                                   @Param("stage") WorkflowStage stage,
                                   @Param("status") com.dsh.platform.domain.ArtifactReviewStatus status);
}
