package com.dsh.platform.service;

import com.dsh.platform.auth.AccessTokenService;
import com.dsh.platform.common.ApiException;
import com.dsh.platform.domain.UserEntity;
import com.dsh.platform.repo.AccessTokenRepository;
import com.dsh.platform.repo.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;
    private final AccessTokenRepository accessTokenRepository;
    private final AccessTokenService accessTokenService;

    @Transactional
    public UserEntity create(String displayName, Integer maxConcurrent) {
        if (displayName == null || displayName.isBlank()) {
            throw ApiException.badRequest("请填写用户名称");
        }
        UserEntity user = new UserEntity();
        user.setDisplayName(displayName.trim());
        user.setMaxConcurrent(maxConcurrent == null || maxConcurrent <= 0 ? 2 : maxConcurrent);
        return userRepository.save(user);
    }

    @Transactional
    public AccessTokenService.IssuedToken issueToken(UUID userId, String label) {
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> ApiException.notFound("用户不存在"));
        return accessTokenService.issue(user, label);
    }

    public List<UserEntity> list() {
        return userRepository.findAllByOrderByCreatedAtDesc();
    }

    public List<com.dsh.platform.domain.AccessTokenEntity> tokens(UUID userId) {
        return accessTokenRepository.findByUserIdOrderByCreatedAtDesc(userId);
    }
}
