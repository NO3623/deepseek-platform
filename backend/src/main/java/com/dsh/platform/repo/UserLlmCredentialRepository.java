package com.dsh.platform.repo;

import com.dsh.platform.domain.UserLlmCredentialEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface UserLlmCredentialRepository extends JpaRepository<UserLlmCredentialEntity, UUID> {
    Optional<UserLlmCredentialEntity> findByUserId(UUID userId);

    void deleteByUserId(UUID userId);
}
