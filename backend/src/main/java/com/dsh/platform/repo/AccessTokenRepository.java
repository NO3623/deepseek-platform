package com.dsh.platform.repo;

import com.dsh.platform.domain.AccessTokenEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AccessTokenRepository extends JpaRepository<AccessTokenEntity, UUID> {
    Optional<AccessTokenEntity> findByTokenHash(String tokenHash);

    List<AccessTokenEntity> findByUserIdOrderByCreatedAtDesc(UUID userId);

    long countByUserIdAndRevokedAtIsNull(UUID userId);

    @Modifying
    @Transactional
    @Query("update AccessTokenEntity t set t.revokedAt = :now where t.userId = :userId and t.revokedAt is null")
    int revokeActiveByUserId(@Param("userId") UUID userId, @Param("now") Instant now);
}
