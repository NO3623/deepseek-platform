package com.dsh.platform.repo;

import com.dsh.platform.domain.WorkflowDecisionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface WorkflowDecisionRepository extends JpaRepository<WorkflowDecisionEntity, UUID> {
    List<WorkflowDecisionEntity> findByWorkflowRunIdOrderByCreatedAtAsc(UUID workflowRunId);
}
