package dev.softwarefactory.runs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RunWorkspaceServiceTest {
    @TempDir Path temporaryDirectory;

    @Test
    void givesEachRunItsOwnDirectoryUnderConfiguredRoot() throws Exception {
        RunWorkspaceService workspaces = new RunWorkspaceService(temporaryDirectory.resolve("projects").toString());
        UUID firstRun = UUID.randomUUID();
        UUID secondRun = UUID.randomUUID();

        Path first = workspaces.workspaceFor(firstRun);
        Path second = workspaces.workspaceFor(secondRun);

        assertEquals(temporaryDirectory.resolve("projects").toRealPath(), first.getParent());
        assertEquals(firstRun.toString(), first.getFileName().toString());
        assertEquals(secondRun.toString(), second.getFileName().toString());
        assertFalse(first.equals(second));
        Files.writeString(first.resolve("only-first.txt"), "first run");
        assertFalse(Files.exists(second.resolve("only-first.txt")));
    }

    @Test
    void rejectsRunDirectorySymlinkThatEscapesWorkspaceRoot() throws Exception {
        Path root = temporaryDirectory.resolve("projects");
        Path outside = temporaryDirectory.resolve("outside");
        Files.createDirectories(root);
        Files.createDirectories(outside);
        UUID runId = UUID.randomUUID();
        Files.createSymbolicLink(root.resolve(runId.toString()), outside);

        RunWorkspaceService workspaces = new RunWorkspaceService(root.toString());
        assertThrows(IllegalStateException.class, () -> workspaces.workspaceFor(runId));
    }
}
