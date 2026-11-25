package com.dsh.platform.workflow;

import com.dsh.platform.domain.WorkflowRunEntity;
import com.dsh.platform.domain.WorkflowStageRunEntity;
import com.dsh.platform.domain.WorkflowStageStatus;
import com.dsh.platform.domain.WorkflowStatus;
import com.dsh.platform.repo.WorkflowRunRepository;
import com.dsh.platform.repo.WorkflowStageRunRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class WorkflowRecoveryService {

    private final WorkflowStageRunRepository stageRunRepository;
    private final WorkflowRunRepository workflowRepository;

    /**
     * The current deployment is single-instance. Any queued/running stage left in
     * the database at boot was interrupted by a process restart and is safe to retry.
     */
    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void markInterruptedStages() {
        List<WorkflowStageRunEntity> interrupted = stageRunRepository.findByStatusIn(
                List.of(WorkflowStageStatus.QUEUED, WorkflowStageStatus.RUNNING));
        for (WorkflowStageRunEntity stageRun : interrupted) {
            stageRun.setStatus(WorkflowStageStatus.FAILED);
            stageRun.setErrorCode("server_restarted");
            stageRun.setErrorMessage("服务重启中断了阶段任务，请重试。");
            stageRun.setFinishedAt(Instant.now());
            stageRunRepository.save(stageRun);
            workflowRepository.findById(stageRun.getWorkflowRunId()).ifPresent(workflow -> {
                workflow.setStatus(WorkflowStatus.FAILED);
                workflow.setCurrentStage(stageRun.getStage());
                workflowRepository.save(workflow);
            });
            log.warn("Marked interrupted workflow stage {} as failed after restart", stageRun.getId());
        }
    }
}
