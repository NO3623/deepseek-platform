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
@Table(name = "users")
public class UserEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "display_name", nullable = false, length = 120)
    private String displayName;

    @Column(length = 64, unique = true)
    private String username;

    @Column(name = "password_hash", length = 160)
    private String passwordHash;

    @Column(name = "must_change_password", nullable = false, columnDefinition = "boolean default true")
    private boolean mustChangePassword = true;

    @Column(nullable = false, length = 20)
    private String status = "ACTIVE";

    @Column(name = "max_concurrent", nullable = false)
    private int maxConcurrent = 2;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
