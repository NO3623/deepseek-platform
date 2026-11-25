package com.dsh.platform.workflow;

import com.dsh.platform.domain.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WorkflowPolicyTest {

    @Test
    void assertionsRequireApprovedTestPoints() {
        WorkflowRunEntity workflow = workflow(WorkflowStatus.READY);
        WorkflowArtifactEntity points = artifact(ArtifactReviewStatus.PENDING);

        assertFalse(WorkflowPolicy.canStart(workflow, WorkflowStage.ASSERTIONS, points, null));

        points.setReviewStatus(ArtifactReviewStatus.APPROVED);
        assertTrue(WorkflowPolicy.canStart(workflow, WorkflowStage.ASSERTIONS, points, null));
    }

    @Test
    void pendingOrCancelledWorkflowCannotStartAnotherStage() {
        WorkflowArtifactEntity points = artifact(ArtifactReviewStatus.APPROVED);
        assertFalse(WorkflowPolicy.canStart(workflow(WorkflowStatus.RUNNING),
                WorkflowStage.TEST_POINTS, points, null));
        assertFalse(WorkflowPolicy.canStart(workflow(WorkflowStatus.WAITING_REVIEW),
                WorkflowStage.TEST_POINTS, points, null));
        assertFalse(WorkflowPolicy.canStart(workflow(WorkflowStatus.CANCELLED),
                WorkflowStage.TEST_POINTS, points, null));
    }

    @Test
    void testPointsCanBeRegeneratedAfterRejection() {
        WorkflowRunEntity workflow = workflow(WorkflowStatus.NEEDS_REVISION);
        assertTrue(WorkflowPolicy.canStart(workflow, WorkflowStage.TEST_POINTS, null, null));
    }

    private WorkflowRunEntity workflow(WorkflowStatus status) {
        WorkflowRunEntity workflow = new WorkflowRunEntity();
        workflow.setStatus(status);
        return workflow;
    }

    private WorkflowArtifactEntity artifact(ArtifactReviewStatus status) {
        WorkflowArtifactEntity artifact = new WorkflowArtifactEntity();
        artifact.setReviewStatus(status);
        return artifact;
    }
}
