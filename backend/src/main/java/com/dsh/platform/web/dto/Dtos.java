package com.dsh.platform.web.dto;

import com.dsh.platform.domain.ChatSession;
import com.dsh.platform.domain.StoredFile;
import com.dsh.platform.domain.UserEntity;

import java.time.Instant;
import java.util.UUID;

public final class Dtos {

    private Dtos() {
    }

    public record UserView(UUID id, String displayName, String status, int maxConcurrent, Instant createdAt) {
        public static UserView of(UserEntity user) {
            return new UserView(user.getId(), user.getDisplayName(), user.getStatus(),
                    user.getMaxConcurrent(), user.getCreatedAt());
        }
    }

    public record FileView(UUID id, String name, String mime, long size, Instant createdAt) {
        public static FileView of(StoredFile file) {
            return new FileView(file.getId(), file.getName(), file.getMime(), file.getSizeBytes(), file.getCreatedAt());
        }
    }

    public record SessionView(UUID id, String title, String model, String status,
                              Instant lastActiveAt, Instant createdAt, boolean running) {
        public static SessionView of(ChatSession session, boolean running) {
            return new SessionView(session.getId(), session.getTitle(), session.getModel(),
                    session.getStatus().name(), session.getLastActiveAt(), session.getCreatedAt(), running);
        }
    }

    public record CreateSessionRequest(String title, String model) {
    }

    public record RenameSessionRequest(String title) {
    }

    public record PromptRequest(String text) {
    }

    public record AddFilesRequest(java.util.List<UUID> fileIds) {
    }

    public record CreateUserRequest(String displayName, Integer maxConcurrent) {
    }

    public record CreateTokenRequest(String label) {
    }

    public record UserCreated(UserView user, String token, String entryPath) {
    }
}
