package com.dsh.platform.repo;

import com.dsh.platform.domain.WorkflowStage;
import com.dsh.platform.domain.WorkflowStageRunEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WorkflowStageRunRepository extends JpaRepository<WorkflowStageRunEntity, UUID> {
    List<WorkflowStageRunEntity> findTop100ByWorkflowRunIdOrderByCreatedAtAsc(UUID workflowRunId);

    List<WorkflowStageRunEntity> findTop20ByWorkflowRunIdAndStageOrderByAttemptDesc(
            UUID workflowRunId, WorkflowStage stage);

    Optional<WorkflowStageRunEntity> findByWorkflowRunIdAndIdempotencyKey(UUID workflowRunId, String idempotencyKey);

    int countByWorkflowRunIdAndStage(UUID workflowRunId, WorkflowStage stage);

    List<WorkflowStageRunEntity> findByStatusIn(List<com.dsh.platform.domain.WorkflowStageStatus> statuses);
}
