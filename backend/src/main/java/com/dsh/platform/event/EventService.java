package com.dsh.platform.event;

import com.dsh.platform.domain.SessionEventEntity;
import com.dsh.platform.repo.AnalysisRunRepository;
import com.dsh.platform.repo.SessionEventRepository;
import com.dsh.platform.ws.WsHub;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class EventService {

    private final SessionEventRepository eventRepository;
    private final AnalysisRunRepository analysisRunRepository;
    private final WsHub wsHub;
    private final ObjectMapper mapper;

    /**
     * Durable append + live fan-out. Duplicate (session, seq) pairs are skipped,
     * which makes reconnect/replay and resume replay safe.
     */
    public void persistAndBroadcast(UUID sessionId, JsonNode event) {
        if (event == null || event.isMissingNode()) {
            return;
        }
        long seq = event.path("seq").asLong(0);
        String type = event.path("type").asText("unknown");
        try {
            if (!eventRepository.existsBySessionIdAndSeq(sessionId, seq)) {
                SessionEventEntity row = new SessionEventEntity();
                row.setSessionId(sessionId);
                row.setSeq(seq);
                row.setType(type);
                row.setPayload(mapper.writeValueAsString(event));
                eventRepository.save(row);
            }
        } catch (Exception e) {
            // A concurrent insert for the same (session, seq) is harmless.
            log.warn("Failed to persist session event {}#{}: {}", sessionId, seq, e.getMessage());
        }

        if ("turn/end".equals(type)) {
            try {
                analysisRunRepository.findTopBySessionIdOrderByStartedAtDesc(sessionId).ifPresent(run -> {
                    if (run.getEventSeq() < seq) {
                        run.setEventSeq(seq);
                        analysisRunRepository.save(run);
                    }
                });
            } catch (Exception e) {
                log.debug("Failed to update analysis run boundary for {}: {}", sessionId, e.getMessage());
            }
        }

        Map<String, Object> frame = new LinkedHashMap<>();
        frame.put("type", "event");
        frame.put("sessionId", sessionId);
        frame.put("event", event);
        wsHub.broadcast(sessionId, frame);
    }

    public void broadcastStatus(UUID sessionId, String status) {
        Map<String, Object> frame = new LinkedHashMap<>();
        frame.put("type", "status");
        frame.put("sessionId", sessionId);
        frame.put("status", status);
        wsHub.broadcast(sessionId, frame);
    }

    public void broadcastPlain(UUID sessionId, String type, Object payload) {
        Map<String, Object> frame = new LinkedHashMap<>();
        frame.put("type", type);
        frame.put("sessionId", sessionId);
        frame.put("payload", payload);
        wsHub.broadcast(sessionId, frame);
    }
}
