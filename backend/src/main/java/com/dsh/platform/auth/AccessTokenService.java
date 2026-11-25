package com.dsh.platform.auth;

import com.dsh.platform.domain.AccessTokenEntity;
import com.dsh.platform.domain.UserEntity;
import com.dsh.platform.repo.AccessTokenRepository;
import com.dsh.platform.repo.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class AccessTokenService {

    public static final String COOKIE_NAME = "dsh_token";
    public static final Duration SESSION_TTL = Duration.ofDays(30);

    private static final SecureRandom RANDOM = new SecureRandom();

    private final AccessTokenRepository tokenRepository;
    private final UserRepository userRepository;

    /** Creates a new token and returns the only copy of its plaintext value. */
    @Transactional
    public IssuedToken issue(UserEntity user, String label) {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String raw = "dsh_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        AccessTokenEntity entity = new AccessTokenEntity();
        entity.setUserId(user.getId());
        entity.setTokenHash(sha256(raw));
        entity.setTokenPrefix(raw.substring(0, 12));
        entity.setLabel(label);
        entity.setExpiresAt(Instant.now().plus(SESSION_TTL));
        tokenRepository.save(entity);
        return new IssuedToken(entity.getId(), raw, entity.getTokenPrefix());
    }

    @Transactional
    public Optional<UserEntity> resolve(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return Optional.empty();
        }
        Optional<AccessTokenEntity> token = tokenRepository.findByTokenHash(sha256(rawToken));
        if (token.isEmpty()) {
            return Optional.empty();
        }
        AccessTokenEntity entity = token.get();
        if (entity.getRevokedAt() != null || entity.getExpiresAt() == null
                || !entity.getExpiresAt().isAfter(Instant.now())) {
            return Optional.empty();
        }
        Optional<UserEntity> user = userRepository.findById(entity.getUserId());
        if (user.isEmpty() || !"ACTIVE".equals(user.get().getStatus())) {
            return Optional.empty();
        }
        // Last-use bookkeeping is best effort; never fail authentication because of it.
        entity.setLastUsedAt(Instant.now());
        tokenRepository.save(entity);
        return user;
    }

    @Transactional
    public void revoke(java.util.UUID tokenId) {
        tokenRepository.findById(tokenId).ifPresent(token -> token.setRevokedAt(Instant.now()));
    }

    @Transactional
    public void revokeRawToken(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) return;
        tokenRepository.findByTokenHash(sha256(rawToken))
                .ifPresent(token -> token.setRevokedAt(Instant.now()));
    }

    public static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public record IssuedToken(java.util.UUID id, String raw, String prefix) {
    }
}
