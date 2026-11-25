package com.dsh.platform.portal;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class WorkspaceSnapshotServiceTest {

    private final WorkspaceSnapshotService service =
            new WorkspaceSnapshotService(null, new ObjectMapper());
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void capturesSqlAndTextFixturesWithContentsAndHashes(@TempDir Path workspace) throws Exception {
        Files.writeString(workspace.resolve("prepare.sql"), "INSERT INTO fixture VALUES (1);\n");
        Files.writeString(workspace.resolve("cases.csv"), "id,expected\n1,ok\n");
        Files.writeString(workspace.resolve("readme.md"), "not a test fixture");

        WorkspaceSnapshotService.WorkspaceSnapshot snapshot = service.capture(workspace);

        assertEquals(2, snapshot.files().size());
        assertEquals(2, snapshot.files().stream().map(WorkspaceSnapshotService.FileEntry::path).distinct().count());
        assertTrue(snapshot.files().stream().allMatch(file -> file.sha256().length() == 64));
        assertTrue(snapshot.files().stream().anyMatch(file -> file.path().equals("prepare.sql")
                && file.content().contains("INSERT INTO fixture")));
        assertTrue(snapshot.files().stream().anyMatch(file -> file.path().equals("cases.csv")
                && file.content().contains("expected")));
        assertFalse(snapshot.files().stream().anyMatch(file -> file.path().endsWith(".md")));
    }

    @Test
    void reportsAddedModifiedAndDeletedFilesAgainstArchiveBaseline(@TempDir Path workspace) throws Exception {
        Files.writeString(workspace.resolve("prepare.sql"), "SELECT 1;\n");
        Files.writeString(workspace.resolve("cases.csv"), "id,expected\n1,ok\n");
        WorkspaceSnapshotService.WorkspaceSnapshot baseline = service.capture(workspace);
        ObjectNode archivedWorkspace = mapper.createObjectNode();
        archivedWorkspace.set("files", mapper.valueToTree(baseline.files()));

        Files.writeString(workspace.resolve("prepare.sql"), "SELECT 2;\n");
        Files.delete(workspace.resolve("cases.csv"));
        Files.writeString(workspace.resolve("new-fixture.json"), "{\"id\":2}");
        WorkspaceSnapshotService.WorkspaceSnapshot current = service.capture(workspace);

        WorkspaceSnapshotService.ChangeReport report =
                WorkspaceSnapshotService.compare(archivedWorkspace, current);

        assertEquals("CHECKED", report.status());
        assertTrue(report.changed());
        assertEquals(java.util.List.of("new-fixture.json"), report.added());
        assertEquals(java.util.List.of("prepare.sql"), report.modified());
        assertEquals(java.util.List.of("cases.csv"), report.deleted());
        assertEquals(3, report.changedCount());
    }

    @Test
    void returnsNotCapturedForLegacyArchiveAndDoesNotInventAChange(@TempDir Path workspace) throws Exception {
        WorkspaceSnapshotService.WorkspaceSnapshot current = service.capture(workspace);

        WorkspaceSnapshotService.ChangeReport report =
                WorkspaceSnapshotService.compare(mapper.createObjectNode(), current);

        assertEquals("BASELINE_NOT_CAPTURED", report.status());
        assertFalse(report.changed());
    }

    @Test
    void refusesToSilentlyTruncateOversizedFixture(@TempDir Path workspace) throws Exception {
        Files.writeString(workspace.resolve("large.sql"), "x".repeat(1024 * 1024 + 1));

        IOException error = assertThrows(IOException.class, () -> service.capture(workspace));

        assertTrue(error.getMessage().contains("超过 1 MiB"));
    }
}
