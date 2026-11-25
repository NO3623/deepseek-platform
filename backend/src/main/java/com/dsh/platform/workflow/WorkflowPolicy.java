package com.dsh.platform.workflow;

import com.dsh.platform.domain.ArtifactReviewStatus;
import com.dsh.platform.domain.WorkflowArtifactEntity;
import com.dsh.platform.domain.WorkflowRunEntity;
import com.dsh.platform.domain.WorkflowStage;
import com.dsh.platform.domain.WorkflowStatus;

import java.util.List;

public final class WorkflowPolicy {
    private WorkflowPolicy() {
    }

    public static boolean canStart(WorkflowRunEntity workflow, WorkflowStage stage,
                                   WorkflowArtifactEntity latestPoints,
                                   WorkflowArtifactEntity latestAssertions) {
        if (workflow.getStatus() == WorkflowStatus.CANCELLED
                || workflow.getStatus() == WorkflowStatus.RUNNING
                || workflow.getStatus() == WorkflowStatus.WAITING_REVIEW) {
            return false;
        }
        if (stage == WorkflowStage.TEST_POINTS) {
            return true;
        }
        return stage == WorkflowStage.ASSERTIONS
                && latestPoints != null
                && latestPoints.getReviewStatus() == ArtifactReviewStatus.APPROVED
                && (latestAssertions == null
                    || latestAssertions.getReviewStatus() != ArtifactReviewStatus.PENDING);
    }

    public static boolean validRisk(String risk) {
        return List.of("LOW", "MEDIUM", "HIGH").contains(risk);
    }
}
