package com.dsh.platform.service;

import com.dsh.platform.auth.AccessTokenService;
import com.dsh.platform.auth.PasswordHasher;
import com.dsh.platform.common.ApiException;
import com.dsh.platform.domain.UserEntity;
import com.dsh.platform.repo.AccessTokenRepository;
import com.dsh.platform.repo.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class AccountService {

    private static final Pattern USERNAME = Pattern.compile("^[a-z0-9][a-z0-9._-]{2,63}$");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final AccessTokenRepository accessTokenRepository;
    private final AccessTokenService accessTokenService;
    private final PasswordHasher passwordHasher;

    @Transactional
    public IssuedCredentials create(String displayName, String rawUsername, Integer maxConcurrent) {
        String name = validateDisplayName(displayName);
        String username = validateUsername(rawUsername);
        if (userRepository.existsByUsername(username)) {
            throw ApiException.conflict("用户名已存在");
        }
        int concurrency = maxConcurrent == null ? 2 : maxConcurrent;
        if (concurrency < 1 || concurrency > 8) {
            throw ApiException.badRequest("最大并发数须在 1 到 8 之间");
        }

        String temporaryPassword = generateTemporaryPassword();
        UserEntity user = new UserEntity();
        user.setDisplayName(name);
        user.setUsername(username);
        user.setPasswordHash(passwordHasher.hash(temporaryPassword));
        user.setMustChangePassword(true);
        user.setMaxConcurrent(concurrency);
        user = userRepository.save(user);
        return new IssuedCredentials(user, temporaryPassword);
    }

    @Transactional
    public IssuedCredentials resetCredentials(UUID userId, String rawUsername) {
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> ApiException.notFound("用户不存在"));
        String username = validateUsername(rawUsername);
        if (userRepository.existsByUsernameAndIdNot(username, userId)) {
            throw ApiException.conflict("用户名已被其他用户使用");
        }

        String temporaryPassword = generateTemporaryPassword();
        user.setUsername(username);
        user.setPasswordHash(passwordHasher.hash(temporaryPassword));
        user.setMustChangePassword(true);
        userRepository.save(user);
        accessTokenRepository.revokeActiveByUserId(userId, Instant.now());
        return new IssuedCredentials(user, temporaryPassword);
    }

    @Transactional
    public UserEntity setStatus(UUID userId, String rawStatus) {
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> ApiException.notFound("用户不存在"));
        String status = rawStatus == null ? "" : rawStatus.trim().toUpperCase(Locale.ROOT);
        if (!"ACTIVE".equals(status) && !"DISABLED".equals(status)) {
            throw ApiException.badRequest("用户状态只支持 ACTIVE 或 DISABLED");
        }
        user.setStatus(status);
        if ("DISABLED".equals(status)) {
            accessTokenRepository.revokeActiveByUserId(userId, Instant.now());
        }
        return userRepository.save(user);
    }

    @Transactional(readOnly = true)
    public Optional<UserEntity> authenticate(String rawUsername, String password) {
        String username = normalizeUsername(rawUsername);
        if (username == null || password == null) return Optional.empty();
        Optional<UserEntity> found = userRepository.findByUsername(username);
        if (found.isEmpty()) return Optional.empty();
        UserEntity user = found.get();
        if (!"ACTIVE".equals(user.getStatus())
                || user.getPasswordHash() == null
                || !passwordHasher.matches(password, user.getPasswordHash())) {
            return Optional.empty();
        }
        return Optional.of(user);
    }

    @Transactional
    public UserEntity changePassword(UUID userId, String currentPassword, String newPassword) {
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> ApiException.notFound("用户不存在"));
        if (user.getPasswordHash() == null
                || !passwordHasher.matches(currentPassword, user.getPasswordHash())) {
            throw ApiException.forbidden("当前密码不正确");
        }
        validatePassword(newPassword);
        if (passwordHasher.matches(newPassword, user.getPasswordHash())) {
            throw ApiException.badRequest("新密码不能与当前密码相同");
        }
        user.setPasswordHash(passwordHasher.hash(newPassword));
        user.setMustChangePassword(false);
        return userRepository.save(user);
    }

    public AccessTokenService.IssuedToken createSession(UserEntity user) {
        return accessTokenService.issue(user, "password-session");
    }

    private String validateDisplayName(String value) {
        if (value == null || value.isBlank() || value.trim().length() > 120) {
            throw ApiException.badRequest("显示名称必填且不能超过 120 个字符");
        }
        return value.trim();
    }

    private String validateUsername(String raw) {
        String username = normalizeUsername(raw);
        if (username == null || !USERNAME.matcher(username).matches()) {
            throw ApiException.badRequest("用户名需为 3–64 位，仅支持字母、数字、点、下划线和连字符");
        }
        return username;
    }

    private String normalizeUsername(String raw) {
        return raw == null ? null : raw.trim().toLowerCase(Locale.ROOT);
    }

    private void validatePassword(String value) {
        if (value == null || value.length() < 12 || value.length() > 128) {
            throw ApiException.badRequest("密码长度须为 12 到 128 个字符");
        }
    }

    private String generateTemporaryPassword() {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public record IssuedCredentials(UserEntity user, String temporaryPassword) {
    }
}
