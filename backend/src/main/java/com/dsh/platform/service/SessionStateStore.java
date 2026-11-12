package com.dsh.platform.service;

import com.dsh.platform.domain.ChatSession;
import com.dsh.platform.domain.SessionStatus;
import com.dsh.platform.domain.UserEntity;
import com.dsh.platform.repo.SessionRepository;
import com.dsh.platform.repo.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Small transactional boundary around session state, shared by the runtime and API layers.
 */
@Service
@RequiredArgsConstructor
public class SessionStateStore {

    private final SessionRepository sessionRepository;
    private final UserRepository userRepository;

    @Transactional
    public void setStatus(UUID sessionId, SessionStatus status) {
        sessionRepository.findById(sessionId).ifPresent(session -> {
            session.setStatus(status);
            session.setLastActiveAt(Instant.now());
        });
    }

    @Transactional
    public void touch(UUID sessionId) {
        sessionRepository.findById(sessionId).ifPresent(session -> session.setLastActiveAt(Instant.now()));
    }

    @Transactional
    public void touchByDshId(String dshSessionId) {
        sessionRepository.findByDshSessionId(dshSessionId)
                .ifPresent(session -> session.setLastActiveAt(Instant.now()));
    }

    public Optional<ChatSession> find(UUID sessionId) {
        return sessionRepository.findById(sessionId);
    }

    public long runningCount() {
        return sessionRepository.countByStatus(SessionStatus.RUNNING);
    }

    public java.util.List<ChatSession> runningSessions() {
        return sessionRepository.findByStatus(SessionStatus.RUNNING);
    }

    public long runningCountForUser(UUID userId) {
        return sessionRepository.countByUserIdAndStatus(userId, SessionStatus.RUNNING);
    }

    public int maxConcurrentForUser(UUID userId) {
        return userRepository.findById(userId).map(UserEntity::getMaxConcurrent).orElse(2);
    }
}
