package com.dsh.platform.service;

import com.dsh.platform.common.ApiException;
import com.dsh.platform.domain.AnalysisRunEntity;
import com.dsh.platform.repo.AnalysisRunRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class AnalysisRunService {

    private static final int MAX_PROMPT_CHARS = 8000;

    private final AnalysisRunRepository repository;
    private final ObjectMapper mapper;

    public AnalysisRunEntity record(UUID userId,
                                    UUID sessionId,
                                    String prompt,
                                    List<Map<String, Object>> workspace,
                                    Map<String, Object> sqlFlow,
                                    long eventSeq) {
        AnalysisRunEntity run = new AnalysisRunEntity();
        run.setUserId(userId);
        run.setSessionId(sessionId);
        run.setStartedAt(Instant.now());
        run.setPrompt(truncate(prompt));
        run.setWorkspaceJson(writeJson(workspace));
        run.setSqlFlowJson(writeJson(sqlFlow));
        run.setEventSeq(eventSeq);
        run.setFileCount(workspace.size());
        run.setTableCount(number(sqlFlow.get("tables")));
        run.setJobCount(number(sqlFlow.get("jobs")));
        return repository.save(run);
    }

    public List<Map<String, Object>> list(UUID userId, UUID sessionId) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (AnalysisRunEntity run : repository.findTop50ByUserIdAndSessionIdOrderByStartedAtDesc(userId, sessionId)) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", run.getId());
            item.put("sessionId", run.getSessionId());
            item.put("startedAt", run.getStartedAt());
            item.put("prompt", run.getPrompt());
            item.put("eventSeq", run.getEventSeq());
            item.put("fileCount", run.getFileCount());
            item.put("tableCount", run.getTableCount());
            item.put("jobCount", run.getJobCount());
            result.add(item);
        }
        return result;
    }

    public Map<String, Object> detail(UUID userId, UUID sessionId, UUID runId) {
        AnalysisRunEntity run = repository.findByIdAndUserIdAndSessionId(runId, userId, sessionId)
                .orElseThrow(() -> ApiException.notFound("执行记录不存在"));

        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", run.getId());
        item.put("sessionId", run.getSessionId());
        item.put("startedAt", run.getStartedAt());
        item.put("prompt", run.getPrompt());
        item.put("eventSeq", run.getEventSeq());
        item.put("fileCount", run.getFileCount());
        item.put("tableCount", run.getTableCount());
        item.put("jobCount", run.getJobCount());
        Object workspace = readJson(run.getWorkspaceJson(), List.of());
        Object sqlFlow = readJson(run.getSqlFlowJson(), emptyFlow());
        item.put("workspace", workspace instanceof List ? workspace : List.of());
        item.put("sqlFlow", sqlFlow instanceof Map ? sqlFlow : emptyFlow());
        return item;
    }

    public void delete(UUID runId) {
        repository.deleteById(runId);
    }

    private String truncate(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        return trimmed.length() > MAX_PROMPT_CHARS ? trimmed.substring(0, MAX_PROMPT_CHARS) : trimmed;
    }

    private String writeJson(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("无法序列化执行快照", e);
        }
    }

    private Object readJson(String json, Object fallback) {
        try {
            return mapper.readValue(json, Object.class);
        } catch (Exception e) {
            log.debug("Cannot parse analysis run snapshot: {}", e.getMessage());
            return fallback;
        }
    }

    private Map<String, Object> emptyFlow() {
        Map<String, Object> flow = new LinkedHashMap<>();
        flow.put("nodes", List.of());
        flow.put("edges", List.of());
        flow.put("files", List.of());
        flow.put("tables", 0);
        flow.put("jobs", 0);
        flow.put("warnings", List.of());
        return flow;
    }

    private int number(Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }
}
