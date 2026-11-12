package com.dsh.platform.service;

import com.dsh.platform.common.ApiException;
import com.dsh.platform.config.PlatformProperties;
import com.dsh.platform.domain.ChatSession;
import com.dsh.platform.domain.SessionFile;
import com.dsh.platform.domain.SessionStatus;
import com.dsh.platform.domain.StoredFile;
import com.dsh.platform.repo.SessionFileRepository;
import com.dsh.platform.repo.SessionRepository;
import com.dsh.platform.runtime.DataPaths;
import com.dsh.platform.runtime.RuntimeRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class SessionService {

    private final SessionRepository sessionRepository;
    private final SessionFileRepository sessionFileRepository;
    private final FileService fileService;
    private final DataPaths dataPaths;
    private final RuntimeRegistry runtimeRegistry;
    private final PlatformProperties properties;

    @Transactional
    public ChatSession create(UUID userId, String title, String model) {
        ChatSession session = new ChatSession();
        session.setUserId(userId);
        session.setTitle(title == null || title.isBlank() ? "新会话" : title.trim());
        session.setModel(model == null || model.isBlank() ? properties.getRuntime().getModel() : model);
        session.setDshSessionId("session-" + UUID.randomUUID());
        session.setStatus(SessionStatus.IDLE);
        session.setLastActiveAt(Instant.now());
        session = sessionRepository.save(session);
        dataPaths.workspaceDir(userId, session.getId());
        return session;
    }

    public List<ChatSession> list(UUID userId) {
        return sessionRepository.findByUserIdOrderByLastActiveAtDesc(userId);
    }

    public ChatSession require(UUID userId, UUID sessionId) {
        return sessionRepository.findByIdAndUserId(sessionId, userId)
                .orElseThrow(() -> ApiException.notFound("会话不存在"));
    }

    @Transactional
    public ChatSession rename(UUID userId, UUID sessionId, String title) {
        ChatSession session = require(userId, sessionId);
        if (title != null && !title.isBlank()) {
            session.setTitle(title.trim().length() > 200 ? title.trim().substring(0, 200) : title.trim());
        }
        return session;
    }

    @Transactional
    public void delete(UUID userId, UUID sessionId) {
        ChatSession session = require(userId, sessionId);
        runtimeRegistry.stop(session);
        sessionRepository.delete(session);
        deleteRecursively(dataPaths.sessionDir(userId, sessionId));
    }

    @Transactional
    public List<SessionFile> addFiles(UUID userId, UUID sessionId, List<UUID> fileIds) {
        ChatSession session = require(userId, sessionId);
        Path workspace = dataPaths.workspaceDir(userId, sessionId);
        List<SessionFile> added = new ArrayList<>();
        for (UUID fileId : fileIds) {
            StoredFile file = fileService.require(userId, fileId);
            if (sessionFileRepository.findBySessionIdAndFileId(sessionId, fileId).isPresent()) {
                continue;
            }
            String relPath = uniqueName(workspace, file.getName());
            try {
                Files.copy(fileService.pathOf(userId, file), workspace.resolve(relPath),
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                throw new IllegalStateException("无法复制文件到工作区: " + e.getMessage(), e);
            }
            SessionFile link = new SessionFile();
            link.setSessionId(sessionId);
            link.setFileId(fileId);
            link.setRelPath(relPath);
            added.add(sessionFileRepository.save(link));
        }
        session.setLastActiveAt(Instant.now());
        return added;
    }

    @Transactional
    public void removeFile(UUID userId, UUID sessionId, UUID fileId) {
        require(userId, sessionId);
        SessionFile link = sessionFileRepository.findBySessionIdAndFileId(sessionId, fileId)
                .orElseThrow(() -> ApiException.notFound("工作区中没有该文件"));
        try {
            Files.deleteIfExists(dataPaths.workspaceDir(userId, sessionId).resolve(link.getRelPath()));
        } catch (IOException ignored) {
        }
        sessionFileRepository.deleteBySessionIdAndFileId(sessionId, fileId);
    }

    /** Attached files plus everything the agent produced inside the workspace. */
    public List<Map<String, Object>> workspaceEntries(UUID userId, UUID sessionId) {
        require(userId, sessionId);
        Path workspace = dataPaths.workspaceDir(userId, sessionId);
        Map<String, SessionFile> attached = new LinkedHashMap<>();
        for (SessionFile link : sessionFileRepository.findBySessionId(sessionId)) {
            attached.put(link.getRelPath(), link);
        }
        List<Map<String, Object>> entries = new ArrayList<>();
        try (var stream = Files.walk(workspace, 3)) {
            stream.filter(Files::isRegularFile)
                    .sorted(Comparator.comparing(Path::toString))
                    .limit(500)
                    .forEach(path -> {
                        String rel = workspace.relativize(path).toString().replace('\\', '/');
                        Map<String, Object> entry = new LinkedHashMap<>();
                        entry.put("name", path.getFileName().toString());
                        entry.put("relPath", rel);
                        entry.put("size", sizeOf(path));
                        entry.put("attached", attached.containsKey(rel));
                        SessionFile link = attached.get(rel);
                        entry.put("fileId", link == null ? null : link.getFileId().toString());
                        entry.put("modifiedAt", modifiedAt(path));
                        entries.add(entry);
                    });
        } catch (IOException e) {
            log.debug("Cannot list workspace {}: {}", workspace, e.getMessage());
        }
        return entries;
    }

    private long sizeOf(Path path) {
        try {
            return Files.size(path);
        } catch (IOException e) {
            return 0;
        }
    }

    private String modifiedAt(Path path) {
        try {
            return Files.getLastModifiedTime(path).toInstant().toString();
        } catch (IOException e) {
            return Instant.now().toString();
        }
    }

    private String uniqueName(Path dir, String name) {
        String candidate = name;
        int counter = 1;
        while (Files.exists(dir.resolve(candidate))) {
            int dot = name.lastIndexOf('.');
            candidate = dot > 0
                    ? name.substring(0, dot) + " (" + counter + ")" + name.substring(dot)
                    : name + " (" + counter + ")";
            counter++;
        }
        return candidate;
    }

    private void deleteRecursively(Path root) {
        if (!Files.exists(root)) {
            return;
        }
        try (var stream = Files.walk(root)) {
            stream.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }
}
