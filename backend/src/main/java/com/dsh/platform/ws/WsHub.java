package com.dsh.platform.ws;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;

@Slf4j
@Component
@RequiredArgsConstructor
public class WsHub {

    private final ObjectMapper mapper;

    private final Map<UUID, Set<WebSocketSession>> subscribers = new ConcurrentHashMap<>();
    private final Map<String, UUID> socketSessions = new ConcurrentHashMap<>();

    public void subscribe(UUID sessionId, WebSocketSession socket) {
        subscribers.computeIfAbsent(sessionId, key -> new CopyOnWriteArraySet<>()).add(socket);
        socketSessions.put(socket.getId(), sessionId);
    }

    public void unsubscribe(WebSocketSession socket) {
        UUID sessionId = socketSessions.remove(socket.getId());
        if (sessionId == null) {
            return;
        }
        Set<WebSocketSession> set = subscribers.get(sessionId);
        if (set != null) {
            set.remove(socket);
            if (set.isEmpty()) {
                subscribers.remove(sessionId);
            }
        }
    }

    public void send(WebSocketSession socket, Object payload) {
        try {
            if (socket.isOpen()) {
                synchronized (socket) {
                    socket.sendMessage(new TextMessage(mapper.writeValueAsString(payload)));
                }
            }
        } catch (IOException e) {
            log.debug("Failed to send websocket frame: {}", e.getMessage());
        }
    }

    public void broadcast(UUID sessionId, Object payload) {
        Set<WebSocketSession> set = subscribers.get(sessionId);
        if (set == null || set.isEmpty()) {
            return;
        }
        String text;
        try {
            text = mapper.writeValueAsString(payload);
        } catch (Exception e) {
            log.warn("Cannot serialize websocket payload", e);
            return;
        }
        for (WebSocketSession socket : set) {
            try {
                if (socket.isOpen()) {
                    synchronized (socket) {
                        socket.sendMessage(new TextMessage(text));
                    }
                }
            } catch (IOException e) {
                log.debug("Failed to broadcast frame: {}", e.getMessage());
            }
        }
    }
}
