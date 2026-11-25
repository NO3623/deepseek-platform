package com.dsh.platform.portal;

import com.dsh.platform.common.ApiException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Set;

/** Parses OpenSSH public keys and computes their SHA256 fingerprint. */
public final class SshPublicKeyParser {

    private static final Set<String> SUPPORTED = Set.of(
            "ssh-rsa",
            "ssh-ed25519",
            "ssh-dss",
            "ecdsa-sha2-nistp256",
            "ecdsa-sha2-nistp384",
            "ecdsa-sha2-nistp521",
            "sk-ssh-ed25519@openssh.com",
            "sk-ecdsa-sha2-nistp256@openssh.com"
    );

    private SshPublicKeyParser() {
    }

    public record Parsed(String keyType, String fingerprint, String normalized) {
    }

    public static Parsed parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw ApiException.badRequest("SSH 公钥不能为空");
        }
        if (raw.length() > 16_384) {
            throw ApiException.badRequest("SSH 公钥过长");
        }
        String[] parts = raw.trim().split("\\s+");
        if (parts.length < 2) {
            throw ApiException.badRequest("SSH 公钥格式无效");
        }
        String keyType = parts[0];
        if (!SUPPORTED.contains(keyType)) {
            throw ApiException.badRequest("不支持的 SSH 公钥类型：" + keyType);
        }
        String base64 = parts[1];
        byte[] blob;
        try {
            blob = Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("SSH 公钥不是有效的 Base64 数据");
        }
        if (blob.length == 0 || blob.length > 4096) {
            throw ApiException.badRequest("SSH 公钥长度无效");
        }
        try {
            String digest = Base64.getEncoder().withoutPadding()
                    .encodeToString(MessageDigest.getInstance("SHA-256").digest(blob));
            return new Parsed(keyType, "SHA256:" + digest, keyType + " " + base64);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot fingerprint SSH key", e);
        }
    }

    /** Exposed for tests. */
    public static String fingerprint(byte[] blob) {
        try {
            String digest = Base64.getEncoder().withoutPadding()
                    .encodeToString(MessageDigest.getInstance("SHA-256").digest(blob));
            return "SHA256:" + digest;
        } catch (Exception e) {
            throw new IllegalStateException("Cannot fingerprint SSH key", e);
        }
    }
}
