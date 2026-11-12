package com.dsh.platform.repo;

import com.dsh.platform.domain.AccessTokenEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AccessTokenRepository extends JpaRepository<AccessTokenEntity, UUID> {
    Optional<AccessTokenEntity> findByTokenHash(String tokenHash);

    List<AccessTokenEntity> findByUserIdOrderByCreatedAtDesc(UUID userId);

    long countByUserIdAndRevokedAtIsNull(UUID userId);
}
