package com.dsh.platform.portal;

import com.dsh.platform.domain.RegressionRunEntity;
import com.dsh.platform.domain.TestArchiveEntity;
import com.dsh.platform.repo.RegressionPlanRepository;
import com.dsh.platform.repo.RegressionRunRepository;
import com.dsh.platform.repo.TestArchiveRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class RegressionRunnerTest {

    @Test
    void workspaceFileChangesAreReportedButDoNotBlockRun() throws Exception {
        RegressionRunRepository runRepository = mock(RegressionRunRepository.class);
        RegressionPlanRepository planRepository = mock(RegressionPlanRepository.class);
        TestArchiveRepository archiveRepository = mock(TestArchiveRepository.class);
        NotificationSender notificationSender = mock(NotificationSender.class);
        WorkspaceSnapshotService workspaceSnapshotService = mock(WorkspaceSnapshotService.class);
        ObjectMapper mapper = new ObjectMapper();

        UUID runId = UUID.randomUUID();
        UUID planId = UUID.randomUUID();
        UUID archiveId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();

        RegressionRunEntity run = new RegressionRunEntity();
        run.setId(runId);
        run.setPlanId(planId);
        run.setArchiveId(archiveId);
        run.setUserId(userId);
        run.setStatus("QUEUED");

        TestArchiveEntity archive = new TestArchiveEntity();
        archive.setId(archiveId);
        archive.setUserId(userId);
        archive.setSessionId(sessionId);
        archive.setSnapshotJson("""
                {"assertions":{"content":{"assertions":[
                  {"id":"a1","description":"read only check","risk":"LOW","sql":"SELECT 1"}
                ]}},"workspace":{"files":[]}}
                """);

        when(runRepository.findById(runId)).thenReturn(Optional.of(run));
        when(runRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(archiveRepository.findById(archiveId)).thenReturn(Optional.of(archive));
        when(planRepository.findById(planId)).thenReturn(Optional.empty());
        when(workspaceSnapshotService.compare(any(), eq(userId), eq(sessionId)))
                .thenReturn(new WorkspaceSnapshotService.ChangeReport(
                        "CHECKED", true, List.of("new.csv"), List.of(), List.of(),
                        "检测到归档后工作区文件有变化；本次回归仍继续执行"));

        RegressionRunner runner = new RegressionRunner(runRepository, planRepository, archiveRepository,
                notificationSender, mapper, workspaceSnapshotService);

        runner.execute(runId);

        assertEquals("SUCCEEDED", run.getStatus());
        var summary = mapper.readTree(run.getSummaryJson());
        assertTrue(summary.path("workspaceChanges").path("changed").asBoolean());
        assertEquals("new.csv", summary.path("workspaceChanges").path("added").get(0).asText());
        assertEquals(1, summary.path("passed").asInt());
        verify(workspaceSnapshotService).compare(any(), eq(userId), eq(sessionId));
        verify(notificationSender, never()).send(any(), any());
    }
}
