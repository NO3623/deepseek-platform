package com.dsh.platform.repo;

import com.dsh.platform.domain.ChatSession;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SessionRepository extends JpaRepository<ChatSession, UUID> {
    List<ChatSession> findByUserIdOrderByLastActiveAtDesc(UUID userId);

    List<ChatSession> findByStatus(com.dsh.platform.domain.SessionStatus status);

    Optional<ChatSession> findByIdAndUserId(UUID id, UUID userId);

    Optional<ChatSession> findByDshSessionId(String dshSessionId);

    long countByUserIdAndStatus(UUID userId, com.dsh.platform.domain.SessionStatus status);

    long countByStatus(com.dsh.platform.domain.SessionStatus status);
}
