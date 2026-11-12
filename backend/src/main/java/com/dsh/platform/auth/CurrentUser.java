package com.dsh.platform.auth;

import java.util.UUID;

/**
 * Request scoped holder for the authenticated platform user.
 */
public final class CurrentUser {

    private static final ThreadLocal<UUID> USER_ID = new ThreadLocal<>();
    private static final ThreadLocal<String> DISPLAY_NAME = new ThreadLocal<>();

    private CurrentUser() {
    }

    public static void set(UUID userId, String displayName) {
        USER_ID.set(userId);
        DISPLAY_NAME.set(displayName);
    }

    public static UUID id() {
        UUID id = USER_ID.get();
        if (id == null) {
            throw new IllegalStateException("No authenticated user in this request");
        }
        return id;
    }

    public static String displayName() {
        return DISPLAY_NAME.get();
    }

    public static void clear() {
        USER_ID.remove();
        DISPLAY_NAME.remove();
    }
}
