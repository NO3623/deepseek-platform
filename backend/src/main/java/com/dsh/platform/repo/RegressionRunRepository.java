package com.dsh.platform.repo;

import com.dsh.platform.domain.RegressionRunEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RegressionRunRepository extends JpaRepository<RegressionRunEntity, UUID> {
    List<RegressionRunEntity> findTop50ByUserIdOrderByCreatedAtDesc(UUID userId);

    List<RegressionRunEntity> findTop50ByPlanIdOrderByCreatedAtDesc(UUID planId);

    Optional<RegressionRunEntity> findByIdAndUserId(UUID id, UUID userId);

    long countByPlanId(UUID planId);

    void deleteByPlanId(UUID planId);
}
