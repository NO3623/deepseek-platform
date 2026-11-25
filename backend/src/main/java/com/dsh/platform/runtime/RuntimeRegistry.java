package com.dsh.platform.runtime;

import com.dsh.platform.common.ApiException;
import com.dsh.platform.config.PlatformProperties;
import com.dsh.platform.domain.ApprovalEntity;
import com.dsh.platform.domain.ChatSession;
import com.dsh.platform.domain.SessionStatus;
import com.dsh.platform.event.EventService;
import com.dsh.platform.repo.ApprovalRepository;
import com.dsh.platform.repo.SessionEventRepository;
import com.dsh.platform.service.SessionStateStore;
import com.dsh.platform.ws.WsHub;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Owns the lifecycle of every harness runtime: start, handshake, prompt, stop and idle reaping.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RuntimeRegistry {

    private final AgentRuntimeProvider provider;
    private final PlatformProperties properties;
    private final SessionStateStore sessionStateStore;
    private final SessionEventRepository eventRepository;
    private final ApprovalRepository approvalRepository;
    private final EventService eventService;
    private final WsHub wsHub;
    private final ObjectMapper mapper;

    private final Map<UUID, AgentRuntime> runtimes = new ConcurrentHashMap<>();
    private final Map<UUID, Object> locks = new ConcurrentHashMap<>();

    public boolean isActive(UUID sessionId) {
        AgentRuntime runtime = runtimes.get(sessionId);
        return runtime != null && runtime.alive();
    }

    /**
     * Starts the harness for a session if needed and completes the protocol handshake.
     */
    public AgentRuntime ensureStarted(ChatSession session) {
        AgentRuntime existing = runtimes.get(session.getId());
        if (existing != null && existing.alive()) {
            return existing;
        }
        synchronized (lockFor(session.getId())) {
            existing = runtimes.get(session.getId());
            if (existing != null && existing.alive()) {
                return existing;
            }
            enforceQuota(session);
            AgentRuntime runtime = provider.start(session, listenerFor(session));
            runtimes.put(session.getId(), runtime);
            try {
                handshake(runtime, session);
                return runtime;
            } catch (Exception e) {
                log.error("Harness handshake failed for session {}", session.getId(), e);
                runtimes.remove(session.getId());
                try {
                    runtime.close();
                } catch (Exception ignored) {
                }
                provider.cleanup(session.getId());
                throw new ApiException(org.springframework.http.HttpStatus.BAD_GATEWAY, "runtime_unavailable",
                        "Agent 运行时启动失败：" + rootMessage(e));
            }
        }
    }

    public JsonNode prompt(ChatSession session, String text) {
        AgentRuntime runtime = ensureStarted(session);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("sessionId", session.getDshSessionId());
        params.put("contentBlocks", List.of(Map.of("type", "text", "text", text)));
        try {
            JsonNode result = runtime.request("session/query", params, Duration.ofSeconds(120))
                    .get(125, TimeUnit.SECONDS);
            sessionStateStore.setStatus(session.getId(), SessionStatus.RUNNING);
            sessionStateStore.touch(session.getId());
            eventService.broadcastStatus(session.getId(), SessionStatus.RUNNING.name());
            return result;
        } catch (Exception e) {
            throw new ApiException(org.springframework.http.HttpStatus.BAD_GATEWAY, "prompt_failed",
                    "发送消息失败：" + rootMessage(e));
        }
    }

    public void stop(ChatSession session) {
        AgentRuntime runtime = runtimes.remove(session.getId());
        sessionStateStore.setStatus(session.getId(), SessionStatus.STOPPED);
        eventService.broadcastStatus(session.getId(), SessionStatus.STOPPED.name());
        if (runtime != null) {
            try {
                runtime.close();
            } catch (Exception e) {
                log.debug("Runtime close failed: {}", e.getMessage());
            }
        }
        provider.cleanup(session.getId());
    }

    public void respondToServerRequest(ChatSession session, String requestId, Object result) {
        AgentRuntime runtime = runtimes.get(session.getId());
        if (runtime == null || !runtime.alive()) {
            throw ApiException.conflict("会话运行时已停止，无法提交审批结果");
        }
        runtime.respond(requestId, result);
    }

    public void shutdownAll() {
        for (UUID id : runtimes.keySet()) {
            AgentRuntime runtime = runtimes.remove(id);
            if (runtime != null) {
                try {
                    runtime.close();
                } catch (Exception ignored) {
                }
            }
            provider.cleanup(id);
        }
    }

    @PreDestroy
    public void onShutdown() {
        shutdownAll();
    }

    /** Sessions left RUNNING by a previous crash have no live harness; mark them interrupted. */
    @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    public void recoverStaleSessions() {
        for (ChatSession session : sessionStateStore.runningSessions()) {
            sessionStateStore.setStatus(session.getId(), SessionStatus.INTERRUPTED);
            log.info("Recovered stale RUNNING session {} as INTERRUPTED", session.getId());
        }
    }

    @Scheduled(fixedDelay = 60_000L)
    public void reapIdleRuntimes() {
        Duration idle = properties.getRuntime().idleTimeout();
        Instant cutoff = Instant.now().minus(idle);
        for (Map.Entry<UUID, AgentRuntime> entry : runtimes.entrySet()) {
            UUID sessionId = entry.getKey();
            AgentRuntime runtime = entry.getValue();
            if (!runtime.alive()) {
                runtimes.remove(sessionId);
                continue;
            }
            sessionStateStore.find(sessionId).ifPresent(session -> {
                if (session.getStatus() != SessionStatus.RUNNING && session.getLastActiveAt().isBefore(cutoff)) {
                    log.info("Reaping idle harness for session {}", sessionId);
                    runtimes.remove(sessionId);
                    runtime.close();
                    provider.cleanup(sessionId);
                    sessionStateStore.setStatus(sessionId, SessionStatus.IDLE);
                    eventService.broadcastStatus(sessionId, SessionStatus.IDLE.name());
                }
            });
        }
    }

    private void handshake(AgentRuntime runtime, ChatSession session) throws Exception {
        PlatformProperties.Runtime runtimeProps = properties.getRuntime();
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("cwd", runtime.workingDirectory());
        params.put("provider", runtimeProps.getProvider());
        params.put("model", ModelCatalog.resolve(session.getModel()));
        if (runtimeProps.getReasoningEffort() != null && !runtimeProps.getReasoningEffort().isBlank()) {
            params.put("reasoningEffort", runtimeProps.getReasoningEffort().trim());
        }
        params.put("approvalRequests", true);
        params.put("capabilities", Map.of("userQuestions", true));
        runtime.request("initialize", params, Duration.ofSeconds(90)).get(95, TimeUnit.SECONDS);

        if (eventRepository.countBySessionId(session.getId()) > 0) {
            runtime.request("session/resume", Map.of("sessionId", session.getDshSessionId()),
                    Duration.ofSeconds(120)).get(125, TimeUnit.SECONDS);
        }
    }

    private void enforceQuota(ChatSession session) {
        if (sessionStateStore.runningCount() >= properties.getRuntime().getMaxConcurrentGlobal()) {
            throw ApiException.tooManyRequests("平台并发会话已达上限，请稍后再试");
        }
        int perUser = Math.min(properties.getRuntime().getMaxConcurrentPerUser(),
                sessionStateStore.maxConcurrentForUser(session.getUserId()));
        if (sessionStateStore.runningCountForUser(session.getUserId()) >= perUser) {
            throw ApiException.tooManyRequests("当前用户并发会话已达上限，请先停止其他任务");
        }
    }

    private RuntimeListener listenerFor(ChatSession session) {
        UUID sessionId = session.getId();
        return new RuntimeListener() {
            @Override
            public void onNotification(String method, JsonNode params) {
                JsonNode payload = params == null ? mapper.createObjectNode() : params;
                switch (method) {
                    case "session.event" -> {
                        JsonNode event = payload.path("event");
                        eventService.persistAndBroadcast(sessionId, event);
                        sessionStateStore.touch(sessionId);
                        String eventType = event.path("type").asText("");
                        if ("turn/start".equals(eventType)) {
                            sessionStateStore.setStatus(sessionId, SessionStatus.RUNNING);
                            eventService.broadcastStatus(sessionId, SessionStatus.RUNNING.name());
                        } else if ("turn/end".equals(eventType)) {
                            sessionStateStore.setStatus(sessionId, SessionStatus.IDLE);
                            eventService.broadcastStatus(sessionId, SessionStatus.IDLE.name());
                        }
                    }
                    case "session.status" -> {
                        String harnessStatus = payload.path("status").asText("idle");
                        SessionStatus status = "running".equalsIgnoreCase(harnessStatus)
                                ? SessionStatus.RUNNING : SessionStatus.IDLE;
                        sessionStateStore.setStatus(sessionId, status);
                        eventService.broadcastStatus(sessionId, status.name());
                    }
                    default -> eventService.broadcastPlain(sessionId, "notification",
                            Map.of("method", method, "params", payload));
                }
            }

            @Override
            public void onServerRequest(String requestId, String method, JsonNode params) {
                JsonNode payload = params == null ? mapper.createObjectNode() : params;
                log.info("Harness asks platform: {} ({}) for session {}", method, requestId, sessionId);
                ApprovalEntity approval = new ApprovalEntity();
                approval.setSessionId(sessionId);
                approval.setRequestId(requestId);
                approval.setKind(method);
                approval.setPayload(payload.toString());
                approvalRepository.save(approval);

                Map<String, Object> frame = new LinkedHashMap<>();
                frame.put("type", "approval");
                frame.put("sessionId", sessionId);
                frame.put("requestId", requestId);
                frame.put("method", method);
                frame.put("payload", payload);
                wsHub.broadcast(sessionId, frame);
            }

            @Override
            public void onExit(int exitCode) {
                AgentRuntime removed = runtimes.remove(sessionId);
                if (removed != null) {
                    removed.markDead();
                }
                sessionStateStore.find(sessionId).ifPresent(current -> {
                    if (current.getStatus() == SessionStatus.RUNNING) {
                        sessionStateStore.setStatus(sessionId, SessionStatus.INTERRUPTED);
                        eventService.broadcastStatus(sessionId, SessionStatus.INTERRUPTED.name());
                    }
                });
                log.info("Harness exited for session {} with code {}", sessionId, exitCode);
            }

            @Override
            public void onStderr(String line) {
                log.debug("[dsh:{}] {}", sessionId, line);
            }
        };
    }

    private Object lockFor(UUID sessionId) {
        return locks.computeIfAbsent(sessionId, key -> new Object());
    }

    private String rootMessage(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null) {
            current = current.getCause();
        }
        return current.getMessage() == null ? current.getClass().getSimpleName() : current.getMessage();
    }
}
