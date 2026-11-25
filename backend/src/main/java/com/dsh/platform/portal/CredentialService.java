package com.dsh.platform.portal;

import com.dsh.platform.common.ApiException;
import com.dsh.platform.domain.UserLlmCredentialEntity;
import com.dsh.platform.domain.UserSshKeyEntity;
import com.dsh.platform.repo.UserLlmCredentialRepository;
import com.dsh.platform.repo.UserSshKeyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CredentialService {

    private static final Set<String> PROVIDERS = Set.of("DEEPSEEK", "OPENAI", "ANTHROPIC", "OPENCODE_GO", "OTHER");

    private final UserLlmCredentialRepository llmRepository;
    private final UserSshKeyRepository sshRepository;
    private final SecretCipher cipher;

    @Transactional(readOnly = true)
    public PortalDtos.LlmCredentialView getLlm(UUID userId) {
        return llmRepository.findByUserId(userId)
                .map(entity -> new PortalDtos.LlmCredentialView(true, entity.getProvider(),
                        entity.getBaseUrl(), entity.getModel(), entity.getKeyHint(), entity.getUpdatedAt()))
                .orElseGet(PortalDtos.LlmCredentialView::empty);
    }

    @Transactional
    public PortalDtos.LlmCredentialView saveLlm(UUID userId, PortalDtos.LlmCredentialRequest request) {
        if (request == null) {
            throw ApiException.badRequest("请求内容不能为空");
        }
        String provider = request.provider() == null ? "" : request.provider().trim().toUpperCase(Locale.ROOT);
        if (!PROVIDERS.contains(provider)) {
            throw ApiException.badRequest("provider 必须是 DEEPSEEK / OPENAI / ANTHROPIC / OTHER");
        }
        String baseUrl = trimToNull(request.baseUrl());
        if (baseUrl != null) {
            validateHttpUrl(baseUrl);
        }
        String model = trimToNull(request.model());
        if (model != null && model.length() > 120) {
            throw ApiException.badRequest("模型名称不能超过 120 个字符");
        }

        UserLlmCredentialEntity entity = llmRepository.findByUserId(userId).orElse(null);
        String apiKey = trimToNull(request.apiKey());
        if (apiKey == null) {
            if (entity == null) {
                throw ApiException.badRequest("首次配置必须提供 API Key");
            }
        } else {
            if (apiKey.length() < 8 || apiKey.length() > 512) {
                throw ApiException.badRequest("API Key 长度必须在 8 到 512 个字符之间");
            }
            if (entity == null) {
                entity = new UserLlmCredentialEntity();
                entity.setUserId(userId);
            }
            entity.setSecretCipher(cipher.encrypt(apiKey));
            entity.setKeyHint(SecretCipher.hint(apiKey));
        }

        entity.setProvider(provider);
        entity.setBaseUrl(baseUrl);
        entity.setModel(model);
        return toView(llmRepository.save(entity));
    }

    @Transactional
    public void deleteLlm(UUID userId) {
        llmRepository.findByUserId(userId).ifPresent(llmRepository::delete);
    }

    @Transactional(readOnly = true)
    public List<PortalDtos.SshKeyView> listSshKeys(UUID userId) {
        return sshRepository.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .map(this::toView)
                .toList();
    }

    @Transactional
    public PortalDtos.SshKeyView addSshKey(UUID userId, PortalDtos.SshKeyRequest request) {
        if (request == null) {
            throw ApiException.badRequest("请求内容不能为空");
        }
        String name = trimToNull(request.name());
        if (name == null || name.length() > 100) {
            throw ApiException.badRequest("公钥名称必填且不能超过 100 个字符");
        }
        SshPublicKeyParser.Parsed parsed = SshPublicKeyParser.parse(request.publicKey());
        if (sshRepository.existsByUserIdAndFingerprint(userId, parsed.fingerprint())) {
            throw ApiException.conflict("该公钥已存在");
        }
        UserSshKeyEntity entity = new UserSshKeyEntity();
        entity.setUserId(userId);
        entity.setName(name);
        entity.setKeyType(parsed.keyType());
        entity.setPublicKey(parsed.normalized());
        entity.setFingerprint(parsed.fingerprint());
        return toView(sshRepository.save(entity));
    }

    @Transactional
    public void deleteSshKey(UUID userId, UUID id) {
        UserSshKeyEntity entity = sshRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> ApiException.notFound("公钥不存在"));
        sshRepository.delete(entity);
    }

    private PortalDtos.LlmCredentialView toView(UserLlmCredentialEntity entity) {
        return new PortalDtos.LlmCredentialView(true, entity.getProvider(), entity.getBaseUrl(),
                entity.getModel(), entity.getKeyHint(), entity.getUpdatedAt());
    }

    private PortalDtos.SshKeyView toView(UserSshKeyEntity entity) {
        return new PortalDtos.SshKeyView(entity.getId(), entity.getName(), entity.getKeyType(),
                entity.getFingerprint(), entity.getPublicKey(), entity.getCreatedAt());
    }

    private void validateHttpUrl(String value) {
        try {
            URI uri = URI.create(value);
            String scheme = uri.getScheme();
            if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))
                    || uri.getHost() == null) {
                throw ApiException.badRequest("Base URL 必须是有效的 http/https 地址");
            }
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("Base URL 格式无效");
        }
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
