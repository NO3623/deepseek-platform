package com.dsh.platform.runtime;

import com.dsh.platform.config.PlatformProperties;
import lombok.Getter;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.UUID;

/**
 * Resolves the on-disk layout of per-user data and its container-side equivalent.
 *
 * <pre>
 * data/users/&lt;userId&gt;/library/...
 * data/users/&lt;userId&gt;/sessions/&lt;sessionId&gt;/dsh-home/...
 * data/users/&lt;userId&gt;/sessions/&lt;sessionId&gt;/workspace/...
 * data/users/&lt;userId&gt;/sessions/&lt;sessionId&gt;/logs/...
 * </pre>
 *
 * Every session gets its own DSH home so that two concurrently running
 * containers never share a writable harness state directory.
 */
@Component
public class DataPaths {

    @Getter
    private final Path dataDir;
    private final String dataMount;

    public DataPaths(PlatformProperties properties) {
        this.dataDir = Paths.get(properties.getDataDir()).toAbsolutePath().normalize();
        this.dataMount = properties.getRuntime().getDataMount();
        try {
            Files.createDirectories(dataDir);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot create data directory " + dataDir, e);
        }
    }

    public String getDataMount() {
        return dataMount;
    }

    public Path userDir(UUID userId) {
        return ensure(dataDir.resolve("users").resolve(userId.toString()));
    }

    public Path libraryDir(UUID userId) {
        return ensure(userDir(userId).resolve("library"));
    }

    public Path sessionDir(UUID userId, UUID sessionId) {
        return ensure(userDir(userId).resolve("sessions").resolve(sessionId.toString()));
    }

    public Path dshHome(UUID userId, UUID sessionId) {
        return ensure(sessionDir(userId, sessionId).resolve("dsh-home"));
    }

    public Path workspaceDir(UUID userId, UUID sessionId) {
        return ensure(sessionDir(userId, sessionId).resolve("workspace"));
    }

    public Path logDir(UUID userId, UUID sessionId) {
        return ensure(sessionDir(userId, sessionId).resolve("logs"));
    }

    /** Maps a host path under the data root into the session container namespace. */
    public String containerPath(Path hostPath) {
        return dataMount + "/" + relativePath(hostPath);
    }

    /**
     * Returns the path relative to the data root, using forward slashes. Session
     * containers mount their own session directory through {@code volume-subpath}
     * so other users' data is not visible inside the container.
     */
    public String relativePath(Path hostPath) {
        Path normalized = hostPath.toAbsolutePath().normalize();
        if (!normalized.startsWith(dataDir)) {
            throw new IllegalArgumentException("Path " + normalized + " is outside data dir " + dataDir);
        }
        return dataDir.relativize(normalized).toString().replace('\\', '/');
    }

    private Path ensure(Path path) {
        try {
            Files.createDirectories(path);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot create directory " + path, e);
        }
        return path;
    }
}
