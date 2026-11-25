package com.dsh.platform.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** A user's SSH public key. Private keys are never accepted or stored. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "user_ssh_keys",
        uniqueConstraints = @UniqueConstraint(name = "uk_user_ssh_fingerprint",
                columnNames = {"user_id", "fingerprint"}),
        indexes = @Index(name = "idx_user_ssh_keys_user", columnList = "user_id, created_at"))
public class UserSshKeyEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(name = "key_type", nullable = false, length = 64)
    private String keyType;

    @Column(name = "public_key", nullable = false, columnDefinition = "text")
    private String publicKey;

    @Column(nullable = false, length = 128)
    private String fingerprint;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
