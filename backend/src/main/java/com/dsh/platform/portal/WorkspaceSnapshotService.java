package com.dsh.platform.portal;

import com.dsh.platform.runtime.DataPaths;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Captures bounded UTF-8 SQL/data fixtures as an immutable archive baseline and
 * compares a workspace against that baseline before a regression run.
 */
@Service
@RequiredArgsConstructor
public class WorkspaceSnapshotService {

    private static final int MAX_DEPTH = 6;
    private static final int MAX_FILES = 100;
    private static final long MAX_FILE_BYTES = 1024L * 1024L;
    private static final long MAX_TOTAL_BYTES = 10L * 1024L * 1024L;
    private static final Set<String> INCLUDED_EXTENSIONS = Set.of(
            ".sql", ".csv", ".tsv", ".json", ".jsonl", ".txt");

    private final DataPaths dataPaths;
    private final ObjectMapper mapper;

    public WorkspaceSnapshot capture(UUID userId, UUID sessionId) throws IOException {
        return capture(dataPaths.workspaceDir(userId, sessionId));
    }

    WorkspaceSnapshot capture(Path workspace) throws IOException {
        Path root = workspace.toAbsolutePath().normalize();
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) {
            return new WorkspaceSnapshot(List.of(), sha256(new byte[0]), 0L);
        }

        List<Path> candidates;
        try (var stream = Files.walk(root, MAX_DEPTH)) {
            candidates = stream
                    .filter(path -> !path.equals(root))
                    .filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                    .filter(WorkspaceSnapshotService::isIncluded)
                    .limit(MAX_FILES + 1L)
                    .toList();
        }
        if (candidates.size() > MAX_FILES) {
            throw new IOException("工作区可归档文件超过 " + MAX_FILES + " 个");
        }
        List<Path> paths = candidates.stream()
                .sorted(Comparator.comparing(path -> relativePath(root, path)))
                .toList();

        List<FileEntry> files = new ArrayList<>(paths.size());
        long totalBytes = 0;
        for (Path path : paths) {
            Path normalized = path.toAbsolutePath().normalize();
            if (!normalized.startsWith(root)) {
                throw new IOException("工作区文件路径越界");
            }
            byte[] bytes;
            try (InputStream input = Files.newInputStream(normalized)) {
                bytes = input.readNBytes((int) MAX_FILE_BYTES + 1);
            }
            if (bytes.length > MAX_FILE_BYTES) {
                throw new IOException("文件超过 1 MiB，无法完整归档：" + relativePath(root, normalized));
            }
            totalBytes += bytes.length;
            if (totalBytes > MAX_TOTAL_BYTES) {
                throw new IOException("工作区可归档文件总量超过 10 MiB");
            }
            files.add(new FileEntry(relativePath(root, normalized), sha256(bytes), decodeUtf8(bytes), bytes.length));
        }

        byte[] manifest = files.stream()
                .map(file -> file.path() + "\0" + file.sha256() + "\n")
                .reduce("", String::concat)
                .getBytes(StandardCharsets.UTF_8);
        return new WorkspaceSnapshot(List.copyOf(files), sha256(manifest), totalBytes);
    }

    public ChangeReport compare(JsonNode archivedWorkspace, UUID userId, UUID sessionId) throws IOException {
        return compare(archivedWorkspace, capture(userId, sessionId));
    }

    static ChangeReport compare(JsonNode archivedWorkspace, WorkspaceSnapshot current) {
        if (archivedWorkspace == null || !archivedWorkspace.path("files").isArray()) {
            return new ChangeReport("BASELINE_NOT_CAPTURED", false, List.of(), List.of(), List.of(),
                    "此归档未保存工作区文件基线");
        }

        Map<String, String> baselineByPath = hashMap(archivedWorkspace.path("files"));
        Map<String, String> currentByPath = current.files().stream()
                .collect(java.util.stream.Collectors.toMap(FileEntry::path, FileEntry::sha256,
                        (first, ignored) -> first, LinkedHashMap::new));

        List<String> added = currentByPath.keySet().stream()
                .filter(path -> !baselineByPath.containsKey(path)).sorted().toList();
        List<String> modified = currentByPath.keySet().stream()
                .filter(baselineByPath::containsKey)
                .filter(path -> !baselineByPath.get(path).equals(currentByPath.get(path)))
                .sorted().toList();
        List<String> deleted = baselineByPath.keySet().stream()
                .filter(path -> !currentByPath.containsKey(path)).sorted().toList();
        boolean changed = !added.isEmpty() || !modified.isEmpty() || !deleted.isEmpty();
        return new ChangeReport("CHECKED", changed, added, modified, deleted,
                changed ? "检测到归档后工作区文件有变化；本次回归仍继续执行" : "工作区文件与归档基线一致");
    }

    public JsonNode toJson(WorkspaceSnapshot snapshot) {
        return mapper.valueToTree(snapshot);
    }

    private static Map<String, String> hashMap(JsonNode files) {
        Map<String, String> result = new LinkedHashMap<>();
        files.forEach(file -> {
            String path = file.path("path").asText("");
            String hash = file.path("sha256").asText("");
            if (!path.isBlank() && !hash.isBlank()) {
                result.put(path, hash);
            }
        });
        return result;
    }

    private static boolean isIncluded(Path path) {
        String name = path.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
        return INCLUDED_EXTENSIONS.stream().anyMatch(name::endsWith);
    }

    private static String relativePath(Path root, Path path) {
        return root.relativize(path).toString().replace('\\', '/');
    }

    private static String decodeUtf8(byte[] bytes) throws CharacterCodingException {
        return StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString();
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception e) {
            throw new IllegalStateException("Cannot hash workspace snapshot", e);
        }
    }

    public record WorkspaceSnapshot(List<FileEntry> files, String manifestHash, long totalBytes) {
    }

    public record FileEntry(String path, String sha256, String content, long sizeBytes) {
    }

    public record ChangeReport(
            String status,
            boolean changed,
            List<String> added,
            List<String> modified,
            List<String> deleted,
            String message
    ) {
        public int changedCount() {
            return added.size() + modified.size() + deleted.size();
        }
    }
}
