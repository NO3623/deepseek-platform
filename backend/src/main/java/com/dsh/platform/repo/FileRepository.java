package com.dsh.platform.repo;

import com.dsh.platform.domain.StoredFile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FileRepository extends JpaRepository<StoredFile, UUID> {
    List<StoredFile> findByUserIdOrderByCreatedAtDesc(UUID userId);

    List<StoredFile> findByUserIdAndNameContainingIgnoreCaseOrderByCreatedAtDesc(UUID userId, String keyword);

    Optional<StoredFile> findByIdAndUserId(UUID id, UUID userId);
}
