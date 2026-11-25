package com.dsh.platform.portal;

import com.dsh.platform.common.ApiException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

class SshPublicKeyParserTest {

    @Test
    void parsesSupportedKeyAndComputesOpenSshFingerprint() {
        String blob = Base64.getEncoder().encodeToString("test-key-blob".getBytes(StandardCharsets.UTF_8));
        SshPublicKeyParser.Parsed parsed = SshPublicKeyParser.parse("ssh-ed25519 " + blob + " user@host");
        assertEquals("ssh-ed25519", parsed.keyType());
        assertTrue(parsed.fingerprint().startsWith("SHA256:"));
        assertFalse(parsed.fingerprint().contains("="));
        assertEquals("ssh-ed25519 " + blob, parsed.normalized());
    }

    @Test
    void rejectsUnknownAlgorithmAndInvalidBase64() {
        assertThrows(ApiException.class, () -> SshPublicKeyParser.parse("ssh-unknown AAAABBBB"));
        assertThrows(ApiException.class, () -> SshPublicKeyParser.parse("ssh-rsa not-base64!!"));
        assertThrows(ApiException.class, () -> SshPublicKeyParser.parse(""));
    }
}
