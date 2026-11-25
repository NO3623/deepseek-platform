package com.dsh.platform.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/**
 * A user's own LLM credential. Only the encrypted secret is stored; reads expose a masked hint.
 * One active credential per user.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "user_llm_credentials",
        uniqueConstraints = @UniqueConstraint(name = "uk_user_llm_credential", columnNames = "user_id"))
public class UserLlmCredentialEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(nullable = false, length = 32)
    private String provider;

    @Column(name = "base_url", length = 500)
    private String baseUrl;

    @Column(length = 120)
    private String model;

    @Column(name = "key_hint", nullable = false, length = 40)
    private String keyHint;

    @Column(name = "secret_cipher", nullable = false, columnDefinition = "text")
    private String secretCipher;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @PreUpdate
    void touch() {
        updatedAt = Instant.now();
    }
}
