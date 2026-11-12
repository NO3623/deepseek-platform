package com.dsh.platform.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "session_files")
public class SessionFile {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "session_id", nullable = false)
    private UUID sessionId;

    @Column(name = "file_id", nullable = false)
    private UUID fileId;

    @Column(name = "rel_path", nullable = false, length = 512)
    private String relPath;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
