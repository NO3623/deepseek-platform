package com.dsh.platform.portal;

import com.dsh.platform.config.PlatformProperties;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SecretCipherTest {

    private SecretCipher cipher() {
        PlatformProperties properties = new PlatformProperties();
        properties.getCredentials().setEncryptionKey("unit-test-encryption-key");
        return new SecretCipher(properties);
    }

    @Test
    void encryptsAndDecryptsRoundTrip() {
        SecretCipher cipher = cipher();
        String secret = "sk-test-1234567890";
        String encrypted = cipher.encrypt(secret);
        assertNotEquals(secret, encrypted);
        assertFalse(encrypted.contains(secret));
        assertEquals(secret, cipher.decrypt(encrypted));
    }

    @Test
    void usesRandomIvForEveryEncryption() {
        SecretCipher cipher = cipher();
        String first = cipher.encrypt("same-secret");
        String second = cipher.encrypt("same-secret");
        assertNotEquals(first, second);
        assertEquals("same-secret", cipher.decrypt(first));
        assertEquals("same-secret", cipher.decrypt(second));
    }

    @Test
    void hintNeverExposesTheWholeSecret() {
        assertEquals("***7890", SecretCipher.hint("sk-test-1234567890"));
        assertEquals("***", SecretCipher.hint("short"));
        assertEquals("", SecretCipher.hint("  "));
    }
}
