package com.dsh.platform.repo;

import com.dsh.platform.domain.SessionEventEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface SessionEventRepository extends JpaRepository<SessionEventEntity, Long> {

    List<SessionEventEntity> findBySessionIdAndSeqGreaterThanOrderBySeqAsc(UUID sessionId, long seq);

    List<SessionEventEntity> findBySessionIdOrderBySeqAsc(UUID sessionId);

    boolean existsBySessionIdAndSeq(UUID sessionId, long seq);

    SessionEventEntity findFirstBySessionIdOrderBySeqDesc(UUID sessionId);

    long countBySessionId(UUID sessionId);
}
