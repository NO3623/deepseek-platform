package com.dsh.platform.repo;

import com.dsh.platform.domain.RegressionPlanEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RegressionPlanRepository extends JpaRepository<RegressionPlanEntity, UUID> {
    List<RegressionPlanEntity> findByUserIdOrderByCreatedAtDesc(UUID userId);

    List<RegressionPlanEntity> findByEnabledTrue();

    Optional<RegressionPlanEntity> findByIdAndUserId(UUID id, UUID userId);

    boolean existsByUserIdAndName(UUID userId, String name);

    boolean existsByUserIdAndNameAndIdNot(UUID userId, String name, UUID id);

    boolean existsByArchiveId(UUID archiveId);
}
