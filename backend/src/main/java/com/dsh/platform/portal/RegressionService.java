package com.dsh.platform.portal;

import com.dsh.platform.common.ApiException;
import com.dsh.platform.config.PlatformProperties;
import com.dsh.platform.domain.RegressionPlanEntity;
import com.dsh.platform.domain.RegressionRunEntity;
import com.dsh.platform.domain.TestArchiveEntity;
import com.dsh.platform.repo.RegressionPlanRepository;
import com.dsh.platform.repo.RegressionRunRepository;
import com.dsh.platform.repo.TestArchiveRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;
import java.util.stream.Collectors;

@Service
public class RegressionService {

    private final RegressionPlanRepository planRepository;
    private final RegressionRunRepository runRepository;
    private final TestArchiveRepository archiveRepository;
    private final ObjectMapper mapper;
    private final SecretCipher cipher;
    private final PlatformProperties properties;
    private final RegressionRunner runner;
    private final TaskExecutor taskExecutor;

    public RegressionService(RegressionPlanRepository planRepository,
                             RegressionRunRepository runRepository,
                             TestArchiveRepository archiveRepository,
                             ObjectMapper mapper,
                             SecretCipher cipher,
                             PlatformProperties properties,
                             RegressionRunner runner,
                             @Qualifier("regressionTaskExecutor") TaskExecutor taskExecutor) {
        this.planRepository = planRepository;
        this.runRepository = runRepository;
        this.archiveRepository = archiveRepository;
        this.mapper = mapper;
        this.cipher = cipher;
        this.properties = properties;
        this.runner = runner;
        this.taskExecutor = taskExecutor;
    }

    @Transactional(readOnly = true)
    public List<PortalDtos.PlanView> listPlans(UUID userId) {
        Map<UUID, String> archiveNames = archiveNames(userId);
        return planRepository.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .map(plan -> toPlanView(plan, archiveNames.get(plan.getArchiveId())))
                .toList();
    }

    @Transactional
    public PortalDtos.PlanView create(UUID userId, PortalDtos.PlanRequest request) {
        if (request == null) {
            throw ApiException.badRequest("请求内容不能为空");
        }
        TestArchiveEntity archive = requireArchive(userId, request.archiveId());
        String name = requireName(request.name());
        if (planRepository.existsByUserIdAndName(userId, name)) {
            throw ApiException.conflict("计划名称已存在");
        }
        RegressionPlanEntity plan = new RegressionPlanEntity();
        plan.setUserId(userId);
        plan.setArchiveId(archive.getId());
        plan.setName(name);
        plan.setCronExpression(RegressionSchedule.normalize(request.cronExpression()));
        plan.setTimezone(RegressionSchedule.zone(request.timezone()).getId());
        plan.setEnabled(request.enabled() == null || request.enabled());
        NotificationConfig notification = resolveNotification(
                request.notificationChannel(), request.notificationTarget(), null);
        applyNotification(plan, notification);
        plan = planRepository.save(plan);
        return toPlanView(plan, archive.getName());
    }

    @Transactional
    public PortalDtos.PlanView update(UUID userId, UUID id, PortalDtos.PlanRequest request) {
        RegressionPlanEntity plan = requirePlan(userId, id);
        if (request == null) {
            throw ApiException.badRequest("请求内容不能为空");
        }
        String archiveName = archiveRepository.findById(plan.getArchiveId())
                .map(TestArchiveEntity::getName).orElse(null);
        if (request.archiveId() != null) {
            TestArchiveEntity archive = requireArchive(userId, request.archiveId());
            plan.setArchiveId(archive.getId());
            archiveName = archive.getName();
        }
        if (request.name() != null) {
            String name = requireName(request.name());
            if (planRepository.existsByUserIdAndNameAndIdNot(userId, name, id)) {
                throw ApiException.conflict("计划名称已存在");
            }
            plan.setName(name);
        }
        if (request.cronExpression() != null) {
            plan.setCronExpression(RegressionSchedule.normalize(request.cronExpression()));
        }
        if (request.timezone() != null) {
            plan.setTimezone(RegressionSchedule.zone(request.timezone()).getId());
        }
        if (request.enabled() != null) {
            plan.setEnabled(request.enabled());
        }
        if (request.notificationChannel() != null) {
            applyNotification(plan, resolveNotification(
                    request.notificationChannel(), request.notificationTarget(), plan));
        } else if (request.notificationTarget() != null) {
            applyNotification(plan, resolveNotification(
                    plan.getNotificationChannel(), request.notificationTarget(), plan));
        }
        plan = planRepository.save(plan);
        return toPlanView(plan, archiveName);
    }

    @Transactional
    public void delete(UUID userId, UUID id) {
        RegressionPlanEntity plan = requirePlan(userId, id);
        runRepository.deleteByPlanId(id);
        planRepository.delete(plan);
    }

    @Transactional
    public PortalDtos.RunView runNow(UUID userId, UUID planId) {
        RegressionPlanEntity plan = requirePlan(userId, planId);
        RegressionRunEntity run = newRun(plan, "MANUAL");
        run = runRepository.save(run);
        dispatchAfterCommit(run.getId());
        return toRunView(run);
    }

    /** Called by the scheduler for every enabled plan; only creates a run when the cron is due. */
    @Transactional
    public void triggerScheduled(UUID planId) {
        RegressionPlanEntity plan = planRepository.findById(planId).orElse(null);
        if (plan == null || !plan.isEnabled() || plan.getCronExpression() == null) {
            return;
        }
        Instant base = plan.getLastRunAt() != null ? plan.getLastRunAt() : plan.getCreatedAt();
        Instant next = RegressionSchedule.next(plan.getCronExpression(), plan.getTimezone(), base);
        Instant now = Instant.now();
        if (next == null || next.isAfter(now)) {
            return;
        }
        plan.setLastRunAt(now);
        planRepository.save(plan);
        RegressionRunEntity run = newRun(plan, "SCHEDULE");
        run = runRepository.save(run);
        dispatchAfterCommit(run.getId());
    }

    @Transactional(readOnly = true)
    public List<PortalDtos.RunView> listRuns(UUID userId, UUID planId) {
        requirePlan(userId, planId);
        Map<UUID, String> planNames = planNames(userId);
        Map<UUID, String> archiveNames = archiveNames(userId);
        return runRepository.findTop50ByPlanIdOrderByCreatedAtDesc(planId).stream()
                .map(run -> toRunView(run, planNames.get(run.getPlanId()), archiveNames.get(run.getArchiveId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<PortalDtos.RunView> recentRuns(UUID userId, int limit) {
        int safeLimit = Math.min(Math.max(limit, 1), 100);
        Map<UUID, String> planNames = planNames(userId);
        Map<UUID, String> archiveNames = archiveNames(userId);
        return runRepository.findTop50ByUserIdOrderByCreatedAtDesc(userId).stream()
                .limit(safeLimit)
                .map(run -> toRunView(run, planNames.get(run.getPlanId()), archiveNames.get(run.getArchiveId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public PortalDtos.RunView getRun(UUID userId, UUID id) {
        RegressionRunEntity run = runRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> ApiException.notFound("执行记录不存在"));
        return toRunView(run);
    }

    private RegressionPlanEntity requirePlan(UUID userId, UUID id) {
        if (id == null) {
            throw ApiException.badRequest("planId 必填");
        }
        return planRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> ApiException.notFound("计划不存在"));
    }

    private TestArchiveEntity requireArchive(UUID userId, UUID archiveId) {
        if (archiveId == null) {
            throw ApiException.badRequest("请选择归档");
        }
        return archiveRepository.findByIdAndUserId(archiveId, userId)
                .orElseThrow(() -> ApiException.notFound("归档不存在"));
    }

    private String requireName(String raw) {
        if (raw == null || raw.isBlank() || raw.trim().length() > 120) {
            throw ApiException.badRequest("计划名称必填且不能超过 120 个字符");
        }
        return raw.trim();
    }

    private record NotificationConfig(String channel, String cipher, String hint) {
    }

    private NotificationConfig resolveNotification(String channelRaw, String targetRaw,
                                                   RegressionPlanEntity existing) {
        String channel = NotificationTargets.normalizeChannel(channelRaw);
        boolean keepExisting = existing != null
                && channel.equals(existing.getNotificationChannel())
                && (targetRaw == null || targetRaw.isBlank())
                && existing.getNotificationTargetCipher() != null;
        if (keepExisting) {
            return new NotificationConfig(channel, existing.getNotificationTargetCipher(),
                    existing.getNotificationTargetHint());
        }
        String target = NotificationTargets.validateAndNormalize(
                channel, targetRaw, properties.getRegression().isAllowPrivateWebhooks());
        if (target == null) {
            return new NotificationConfig(channel, null, null);
        }
        return new NotificationConfig(channel, cipher.encrypt(target),
                NotificationTargets.hint(channel, target));
    }

    private void applyNotification(RegressionPlanEntity plan, NotificationConfig config) {
        plan.setNotificationChannel(config.channel());
        plan.setNotificationTargetCipher(config.cipher());
        plan.setNotificationTargetHint(config.hint());
    }

    private RegressionRunEntity newRun(RegressionPlanEntity plan, String triggerType) {
        RegressionRunEntity run = new RegressionRunEntity();
        run.setPlanId(plan.getId());
        run.setUserId(plan.getUserId());
        run.setArchiveId(plan.getArchiveId());
        run.setStatus("QUEUED");
        run.setMode("DRY_RUN");
        run.setTriggerType(triggerType);
        return run;
    }

    private void dispatchAfterCommit(UUID runId) {
        Runnable submit = () -> {
            try {
                taskExecutor.execute(() -> runner.execute(runId));
            } catch (RejectedExecutionException e) {
                markQueueFull(runId);
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    submit.run();
                }
            });
        } else {
            submit.run();
        }
    }

    private void markQueueFull(UUID runId) {
        runRepository.findById(runId).ifPresent(run -> {
            run.setStatus("FAILED");
            run.setErrorMessage("回归任务队列已满，请稍后重试");
            run.setFinishedAt(Instant.now());
            runRepository.save(run);
        });
    }

    private PortalDtos.PlanView toPlanView(RegressionPlanEntity plan, String archiveName) {
        Instant next = plan.isEnabled() && plan.getCronExpression() != null
                ? RegressionSchedule.next(plan.getCronExpression(), plan.getTimezone(), Instant.now())
                : null;
        return new PortalDtos.PlanView(plan.getId(), plan.getArchiveId(), archiveName, plan.getName(),
                plan.getCronExpression(), plan.getTimezone(), plan.isEnabled(),
                plan.getNotificationChannel(), plan.getNotificationTargetHint(),
                plan.getLastRunAt(), next, plan.getCreatedAt(), plan.getUpdatedAt());
    }

    private PortalDtos.RunView toRunView(RegressionRunEntity run) {
        String planName = planRepository.findById(run.getPlanId())
                .map(RegressionPlanEntity::getName).orElse(null);
        String archiveName = archiveRepository.findById(run.getArchiveId())
                .map(TestArchiveEntity::getName).orElse(null);
        return toRunView(run, planName, archiveName);
    }

    private PortalDtos.RunView toRunView(RegressionRunEntity run, String planName, String archiveName) {
        JsonNode summary = null;
        if (run.getSummaryJson() != null) {
            try {
                summary = mapper.readTree(run.getSummaryJson());
            } catch (Exception ignored) {
                summary = null;
            }
        }
        int total = summary == null ? 0 : summary.path("total").asInt();
        int passed = summary == null ? 0 : summary.path("passed").asInt();
        int blocked = summary == null ? 0 : summary.path("blocked").asInt();
        int highRisk = summary == null ? 0 : summary.path("highRisk").asInt();
        JsonNode items = summary == null ? mapper.createArrayNode() : summary.path("items");
        JsonNode workspaceChanges = summary == null ? mapper.createObjectNode()
                : summary.path("workspaceChanges");
        return new PortalDtos.RunView(run.getId(), run.getPlanId(), planName, run.getArchiveId(),
                archiveName, run.getStatus(), run.getMode(), run.getTriggerType(),
                total, passed, blocked, highRisk, items, workspaceChanges, run.getErrorMessage(),
                run.getNotificationStatus(), run.getNotificationMessage(),
                run.getCreatedAt(), run.getStartedAt(), run.getFinishedAt());
    }

    private Map<UUID, String> planNames(UUID userId) {
        return planRepository.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .collect(Collectors.toMap(RegressionPlanEntity::getId, RegressionPlanEntity::getName));
    }

    private Map<UUID, String> archiveNames(UUID userId) {
        return archiveRepository.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .collect(Collectors.toMap(TestArchiveEntity::getId, TestArchiveEntity::getName));
    }
}
