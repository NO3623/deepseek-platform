package com.dsh.platform.auth;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PasswordHasherTest {

    private final PasswordHasher hasher = new PasswordHasher();

    @Test
    void hashesPasswordsWithUniqueSaltsAndVerifiesThem() {
        String first = hasher.hash("correct horse battery staple");
        String second = hasher.hash("correct horse battery staple");

        assertNotEquals(first, second);
        assertFalse(first.contains("correct horse battery staple"));
        assertTrue(hasher.matches("correct horse battery staple", first));
        assertFalse(hasher.matches("incorrect password", first));
    }

    @Test
    void rejectsMalformedHashes() {
        assertFalse(hasher.matches("some password", "not-a-password-hash"));
    }
}
