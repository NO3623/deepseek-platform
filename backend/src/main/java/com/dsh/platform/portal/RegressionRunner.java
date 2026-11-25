package com.dsh.platform.portal;

import com.dsh.platform.domain.RegressionPlanEntity;
import com.dsh.platform.domain.RegressionRunEntity;
import com.dsh.platform.domain.TestArchiveEntity;
import com.dsh.platform.repo.RegressionPlanRepository;
import com.dsh.platform.repo.RegressionRunRepository;
import com.dsh.platform.repo.TestArchiveRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.UUID;

/**
 * Executes one regression run. The first release is a dry-run safety scan: it validates the
 * archived assertions but never connects to a database.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RegressionRunner {

    private final RegressionRunRepository runRepository;
    private final RegressionPlanRepository planRepository;
    private final TestArchiveRepository archiveRepository;
    private final NotificationSender notificationSender;
    private final ObjectMapper mapper;
    private final WorkspaceSnapshotService workspaceSnapshotService;

    public void execute(UUID runId) {
        RegressionRunEntity run = runRepository.findById(runId).orElse(null);
        if (run == null || !"QUEUED".equals(run.getStatus())) {
            return;
        }
        run.setStatus("RUNNING");
        run.setStartedAt(Instant.now());
        run = runRepository.save(run);

        try {
            TestArchiveEntity archive = archiveRepository.findById(run.getArchiveId())
                    .orElseThrow(() -> new IllegalStateException("归档已不存在"));
            JsonNode assertions = mapper.readTree(archive.getSnapshotJson())
                    .path("assertions").path("content").path("assertions");
            WorkspaceSnapshotService.ChangeReport workspaceChanges;
            try {
                JsonNode archivedWorkspace = mapper.readTree(archive.getSnapshotJson()).path("workspace");
                workspaceChanges = workspaceSnapshotService.compare(
                        archivedWorkspace, archive.getUserId(), archive.getSessionId());
            } catch (Exception e) {
                log.warn("Cannot compare workspace with archive baseline for regression run {}: {}",
                        runId, e.getMessage());
                workspaceChanges = new WorkspaceSnapshotService.ChangeReport(
                        "CHECK_FAILED", false, java.util.List.of(), java.util.List.of(), java.util.List.of(),
                        "无法检查工作区文件变化；本次回归仍继续执行");
            }

            ObjectNode summary = mapper.createObjectNode();
            summary.put("mode", "DRY_RUN");
            summary.put("note", "首版为 dry-run 安全扫描，未连接数据库。");
            summary.set("workspaceChanges", mapper.valueToTree(workspaceChanges));
            ArrayNode items = summary.putArray("items");
            int total = 0;
            int passed = 0;
            int blocked = 0;
            int highRisk = 0;

            for (JsonNode assertion : assertions) {
                total++;
                String assertionId = assertion.path("id").asText();
                String description = assertion.path("description").asText();
                String risk = assertion.path("risk").asText("MEDIUM");
                if ("HIGH".equals(risk)) {
                    highRisk++;
                }
                SqlSafetyChecker.Result result = SqlSafetyChecker.check(assertion.path("sql").asText());
                if (result.safe()) {
                    passed++;
                } else {
                    blocked++;
                }
                ObjectNode item = items.addObject();
                item.put("assertionId", assertionId);
                item.put("description", description);
                item.put("risk", risk);
                item.put("verdict", result.safe() ? "PASS" : "BLOCKED");
                item.put("reason", result.reason());
            }

            summary.put("total", total);
            summary.put("passed", passed);
            summary.put("blocked", blocked);
            summary.put("highRisk", highRisk);

            String status;
            if (total == 0) {
                status = "FAILED";
                run.setErrorMessage("归档中没有可执行的断言");
            } else if (blocked == 0) {
                status = "SUCCEEDED";
            } else {
                status = "FAILED";
                run.setErrorMessage("有 " + blocked + " 条断言未通过只读安全检查");
            }
            run.setSummaryJson(mapper.writeValueAsString(summary));
            run.setStatus(status);
            run.setFinishedAt(Instant.now());
            run = runRepository.save(run);
        } catch (Exception e) {
            log.warn("Regression run {} failed: {}", runId, e.getMessage());
            run.setStatus("FAILED");
            run.setErrorMessage(safeMessage(e));
            run.setFinishedAt(Instant.now());
            run = runRepository.save(run);
        }

        notifyResult(run);
    }

    private void notifyResult(RegressionRunEntity run) {
        RegressionPlanEntity plan = planRepository.findById(run.getPlanId()).orElse(null);
        NotificationSender.Delivery delivery = plan == null
                ? new NotificationSender.Delivery("SKIPPED", "计划已删除，未发送通知")
                : notificationSender.send(plan, run);
        run.setNotificationStatus(delivery.status());
        run.setNotificationMessage(delivery.message());
        runRepository.save(run);
    }

    private String safeMessage(Exception e) {
        String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        return message.length() > 500 ? message.substring(0, 500) : message;
    }
}
