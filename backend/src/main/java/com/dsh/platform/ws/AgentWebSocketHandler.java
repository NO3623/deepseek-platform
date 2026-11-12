package com.dsh.platform.ws;

import com.dsh.platform.service.SessionService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.util.Map;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class AgentWebSocketHandler extends TextWebSocketHandler {

    private final WsHub hub;
    private final SessionService sessionService;
    private final ObjectMapper mapper;

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        log.debug("WebSocket connected: {}", session.getId());
    }

    @Override
    protected void handleTextMessage(WebSocketSession socket, TextMessage message) {
        JsonNode frame;
        try {
            frame = mapper.readTree(message.getPayload());
        } catch (Exception e) {
            hub.send(socket, Map.of("type", "error", "message", "invalid frame"));
            return;
        }
        String type = frame.path("type").asText("");
        switch (type) {
            case "subscribe" -> {
                UUID sessionId;
                try {
                    sessionId = UUID.fromString(frame.path("sessionId").asText());
                } catch (Exception e) {
                    hub.send(socket, Map.of("type", "error", "message", "invalid sessionId"));
                    return;
                }
                UUID userId = (UUID) socket.getAttributes().get("userId");
                try {
                    sessionService.require(userId, sessionId);
                } catch (Exception e) {
                    hub.send(socket, Map.of("type", "error", "message", "session not found"));
                    return;
                }
                hub.subscribe(sessionId, socket);
                hub.send(socket, Map.of("type", "subscribed", "sessionId", sessionId));
            }
            case "unsubscribe" -> hub.unsubscribe(socket);
            case "ping" -> hub.send(socket, Map.of("type", "pong"));
            default -> hub.send(socket, Map.of("type", "error", "message", "unknown frame type"));
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        hub.unsubscribe(session);
    }
}
