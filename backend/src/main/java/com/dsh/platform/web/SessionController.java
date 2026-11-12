package com.dsh.platform.web;

import com.dsh.platform.auth.CurrentUser;
import com.dsh.platform.common.ApiException;
import com.dsh.platform.domain.AnalysisRunEntity;
import com.dsh.platform.domain.ChatSession;
import com.dsh.platform.domain.SessionEventEntity;
import com.dsh.platform.repo.SessionEventRepository;
import com.dsh.platform.runtime.RuntimeRegistry;
import com.dsh.platform.service.AnalysisRunService;
import com.dsh.platform.service.ApprovalService;
import com.dsh.platform.service.AuditService;
import com.dsh.platform.service.SessionService;
import com.dsh.platform.service.SqlFlowService;
import com.dsh.platform.web.dto.Dtos;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("/api/sessions")
@RequiredArgsConstructor
public class SessionController {

    private final SessionService sessionService;
    private final SqlFlowService sqlFlowService;
    private final AnalysisRunService analysisRunService;
    private final RuntimeRegistry runtimeRegistry;
    private final SessionEventRepository eventRepository;
    private final ApprovalService approvalService;
    private final AuditService auditService;
    private final ObjectMapper mapper;

    @GetMapping
    public List<Dtos.SessionView> list() {
        UUID userId = CurrentUser.id();
        return sessionService.list(userId).stream()
                .map(s -> Dtos.SessionView.of(s, runtimeRegistry.isActive(s.getId())))
                .toList();
    }

    @PostMapping
    public Dtos.SessionView create(@RequestBody(required = false) Dtos.CreateSessionRequest body,
                                   HttpServletRequest request) {
        String title = body == null ? null : body.title();
        String model = body == null ? null : body.model();
        ChatSession session = sessionService.create(CurrentUser.id(), title, model);
        auditService.log(CurrentUser.id(), "session.create", session.getId().toString(), session.getTitle(), request);
        return Dtos.SessionView.of(session, false);
    }

    @GetMapping("/{id}")
    public Map<String, Object> get(@PathVariable UUID id) {
        ChatSession session = sessionService.require(CurrentUser.id(), id);
        return Map.of(
                "session", Dtos.SessionView.of(session, runtimeRegistry.isActive(id)),
                "pendingApprovals", approvalService.pending(id)
        );
    }

    @PatchMapping("/{id}")
    public Dtos.SessionView rename(@PathVariable UUID id, @RequestBody Dtos.RenameSessionRequest body) {
        ChatSession session = sessionService.rename(CurrentUser.id(), id, body.title());
        return Dtos.SessionView.of(session, runtimeRegistry.isActive(id));
    }

    @DeleteMapping("/{id}")
    public void delete(@PathVariable UUID id, HttpServletRequest request) {
        sessionService.delete(CurrentUser.id(), id);
        auditService.log(CurrentUser.id(), "session.delete", id.toString(), null, request);
    }

    @GetMapping("/{id}/events")
    public List<JsonNode> events(@PathVariable UUID id, @RequestParam(defaultValue = "0") long afterSeq) {
        sessionService.require(CurrentUser.id(), id);
        List<SessionEventEntity> rows = afterSeq <= 0
                ? eventRepository.findBySessionIdOrderBySeqAsc(id)
                : eventRepository.findBySessionIdAndSeqGreaterThanOrderBySeqAsc(id, afterSeq);
        List<JsonNode> events = new ArrayList<>(rows.size());
        for (SessionEventEntity row : rows) {
            try {
                events.add(mapper.readTree(row.getPayload()));
            } catch (Exception ignored) {
            }
        }
        return events;
    }

    @PostMapping("/{id}/messages")
    public Map<String, Object> message(@PathVariable UUID id, @RequestBody Dtos.PromptRequest body,
                                       HttpServletRequest request) {
        UUID userId = CurrentUser.id();
        ChatSession session = sessionService.require(userId, id);
        String text = body == null ? null : body.text();
        if (text == null || text.isBlank()) {
            throw ApiException.badRequest("消息内容不能为空");
        }
        if (text.length() > 200_000) {
            throw ApiException.badRequest("消息内容过长");
        }

        AnalysisRunEntity run = null;
        try {
            List<Map<String, Object>> workspace = sessionService.workspaceEntries(userId, id);
            boolean hasSql = workspace.stream()
                    .anyMatch(entry -> String.valueOf(entry.get("name")).toLowerCase(Locale.ROOT).endsWith(".sql"));
            if (hasSql) {
                Map<String, Object> flow = sqlFlowService.analyze(userId, id);
                SessionEventEntity last = eventRepository.findFirstBySessionIdOrderBySeqDesc(id);
                long seq = last == null ? 0L : last.getSeq();
                run = analysisRunService.record(userId, id, text, workspace, flow, seq);
            }
        } catch (Exception e) {
            log.warn("Failed to record analysis run for session {}: {}", id, e.getMessage());
        }

        JsonNode result;
        try {
            result = runtimeRegistry.prompt(session, text);
        } catch (RuntimeException e) {
            if (run != null) {
                try {
                    analysisRunService.delete(run.getId());
                } catch (Exception ignored) {
                }
            }
            throw e;
        }

        auditService.log(userId, "session.prompt", id.toString(),
                "chars=" + text.length(), request);
        return Map.of("ok", true, "result", result);
    }

    @PostMapping("/{id}/stop")
    public Map<String, Object> stop(@PathVariable UUID id, HttpServletRequest request) {
        ChatSession session = sessionService.require(CurrentUser.id(), id);
        runtimeRegistry.stop(session);
        auditService.log(CurrentUser.id(), "session.stop", id.toString(), null, request);
        return Map.of("ok", true, "status", "STOPPED");
    }

    @GetMapping("/{id}/workspace")
    public List<Map<String, Object>> workspace(@PathVariable UUID id) {
        return sessionService.workspaceEntries(CurrentUser.id(), id);
    }

    /** Data-lineage graph derived from the .sql jobs in this session workspace. */
    @GetMapping("/{id}/sql-flow")
    public Map<String, Object> sqlFlow(@PathVariable UUID id) {
        UUID userId = CurrentUser.id();
        sessionService.require(userId, id);
        return sqlFlowService.analyze(userId, id);
    }

    @GetMapping("/{id}/analysis-runs")
    public List<Map<String, Object>> analysisRuns(@PathVariable UUID id) {
        UUID userId = CurrentUser.id();
        sessionService.require(userId, id);
        return analysisRunService.list(userId, id);
    }

    @GetMapping("/{id}/analysis-runs/{runId}")
    public Map<String, Object> analysisRun(@PathVariable UUID id, @PathVariable UUID runId) {
        UUID userId = CurrentUser.id();
        sessionService.require(userId, id);
        return analysisRunService.detail(userId, id, runId);
    }

    @PostMapping("/{id}/files")
    public List<Map<String, Object>> addFiles(@PathVariable UUID id, @RequestBody Dtos.AddFilesRequest body) {
        if (body == null || body.fileIds() == null || body.fileIds().isEmpty()) {
            throw ApiException.badRequest("请选择要加入工作区的文件");
        }
        sessionService.addFiles(CurrentUser.id(), id, body.fileIds());
        return sessionService.workspaceEntries(CurrentUser.id(), id);
    }

    @DeleteMapping("/{id}/files/{fileId}")
    public List<Map<String, Object>> removeFile(@PathVariable UUID id, @PathVariable UUID fileId) {
        sessionService.removeFile(CurrentUser.id(), id, fileId);
        return sessionService.workspaceEntries(CurrentUser.id(), id);
    }

    @PostMapping("/{id}/approvals/{requestId}")
    public Map<String, Object> decide(@PathVariable UUID id, @PathVariable String requestId,
                                      @RequestBody ApprovalService.Decision decision,
                                      HttpServletRequest request) {
        ChatSession session = sessionService.require(CurrentUser.id(), id);
        approvalService.decide(session, requestId, decision);
        auditService.log(CurrentUser.id(), "session.approval", id.toString(), requestId, request);
        return Map.of("ok", true);
    }
}
