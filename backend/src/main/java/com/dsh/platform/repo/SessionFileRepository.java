package com.dsh.platform.repo;

import com.dsh.platform.domain.SessionFile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SessionFileRepository extends JpaRepository<SessionFile, UUID> {
    List<SessionFile> findBySessionId(UUID sessionId);

    Optional<SessionFile> findBySessionIdAndFileId(UUID sessionId, UUID fileId);

    @Transactional
    @Modifying
    @Query("delete from SessionFile f where f.sessionId = :sessionId and f.fileId = :fileId")
    void deleteBySessionIdAndFileId(UUID sessionId, UUID fileId);
}
