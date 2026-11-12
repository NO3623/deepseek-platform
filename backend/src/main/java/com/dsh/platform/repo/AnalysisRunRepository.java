package com.dsh.platform.repo;

import com.dsh.platform.domain.AnalysisRunEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AnalysisRunRepository extends JpaRepository<AnalysisRunEntity, UUID> {

    List<AnalysisRunEntity> findTop50ByUserIdAndSessionIdOrderByStartedAtDesc(UUID userId, UUID sessionId);

    Optional<AnalysisRunEntity> findByIdAndUserIdAndSessionId(UUID id, UUID userId, UUID sessionId);

    Optional<AnalysisRunEntity> findTopBySessionIdOrderByStartedAtDesc(UUID sessionId);
}
