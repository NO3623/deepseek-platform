package com.dsh.platform.portal;

import com.dsh.platform.common.ApiException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class NotificationTargetsTest {

    @Test
    void masksEmailAndWebhookTargets() {
        assertEquals("a***@example.com", NotificationTargets.hint("EMAIL", "admin@example.com"));
        assertEquals("https://hooks.example.com/…",
                NotificationTargets.hint("WEBHOOK", "https://hooks.example.com/path?token=secret"));
        assertNull(NotificationTargets.hint("NONE", "https://example.com"));
    }

    @Test
    void rejectsPrivateWebhookByDefault() {
        assertThrows(ApiException.class,
                () -> NotificationTargets.validateAndNormalize("WEBHOOK", "http://localhost/hook", false));
        assertThrows(ApiException.class,
                () -> NotificationTargets.validateAndNormalize("WEBHOOK", "http://127.0.0.1/hook", false));
    }

    @Test
    void allowsPrivateWebhookWhenExplicitlyEnabled() {
        assertEquals("http://localhost/hook", NotificationTargets.validateAndNormalize(
                "WEBHOOK", "http://localhost/hook", true));
    }

    @Test
    void validatesEmailFormat() {
        assertThrows(ApiException.class,
                () -> NotificationTargets.validateAndNormalize("EMAIL", "not-an-email", false));
    }
}
