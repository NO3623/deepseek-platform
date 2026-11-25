package com.dsh.platform.repo;

import com.dsh.platform.domain.UserSshKeyEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserSshKeyRepository extends JpaRepository<UserSshKeyEntity, UUID> {
    List<UserSshKeyEntity> findByUserIdOrderByCreatedAtDesc(UUID userId);

    Optional<UserSshKeyEntity> findByIdAndUserId(UUID id, UUID userId);

    boolean existsByUserIdAndFingerprint(UUID userId, String fingerprint);
}
