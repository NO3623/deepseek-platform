package com.dsh.platform.web.dto;

import com.dsh.platform.domain.ChatSession;
import com.dsh.platform.domain.StoredFile;
import com.dsh.platform.domain.UserEntity;

import java.time.Instant;
import java.util.UUID;

public final class Dtos {

    private Dtos() {
    }

    public record UserView(UUID id, String displayName, String username, String status,
                           int maxConcurrent, boolean mustChangePassword, Instant createdAt) {
        public static UserView of(UserEntity user) {
            return new UserView(user.getId(), user.getDisplayName(), user.getUsername(), user.getStatus(),
                    user.getMaxConcurrent(), user.isMustChangePassword(), user.getCreatedAt());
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

    public record CreateUserRequest(String displayName, Integer maxConcurrent, String username) {
    }

    public record UserCredentialsRequest(String username) {
    }

    public record UserStatusRequest(String status) {
    }

    public record UserCreated(UserView user, String temporaryPassword) {
    }

    public record UserCredentialsIssued(UserView user, String temporaryPassword) {
    }

    public record LoginRequest(String username, String password) {
    }

    public record ChangePasswordRequest(String currentPassword, String newPassword) {
    }

    public record LoginResponse(UserView user, boolean mustChangePassword) {
    }
}
