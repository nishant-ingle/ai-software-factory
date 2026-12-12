package dev.softwarefactory.runs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.runs.RunContracts.Stage;
import dev.softwarefactory.testing.TestAuthoringManifest.Artifact;
import dev.softwarefactory.testing.TestAuthoringManifest.Persisted;
import io.temporal.failure.ApplicationFailure;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorkspaceSetupStageHandlerTest {
    private static final String AUTHORED_TEST = "backend/src/test/java/generated/BooksApiTest.java";
    private static final String TEST_SOURCE = "package generated; class BooksApiTest { @org.junit.jupiter.api.Test void listsBooks() {} }\n";

    @TempDir Path temp;

    @Test
    void materializesVersionedTemplateAndPreservesAuthoredTestExactlyAcrossRetry() throws Exception {
        Path workspace = workspaceWithTest("run-one");
        UUID runId = UUID.randomUUID();
        byte[] sourceBefore = Files.readAllBytes(workspace.resolve(AUTHORED_TEST));
        byte[] manifestBefore = Files.readAllBytes(workspace.resolve(".factory/test-manifest.json"));
        WorkspaceSetupStageHandler handler = handler(actualTemplate());

        var result = handler.execute(runId, workspace, 1, null);
        JsonNode metadata = json().readTree(workspace.resolve(".factory/workspace.json").toFile());

        assertEquals(Stage.WORKSPACE_SETUP, handler.stage());
        assertTrue(result.passed());
        assertTrue(result.summary().contains("1.0.0"));
        assertTrue(result.summary().contains("Preserved and verified 1 E3A test files"));
        assertTrue(Files.isRegularFile(workspace.resolve("backend/pom.xml")));
        assertTrue(Files.isRegularFile(workspace.resolve("frontend/package-lock.json")));
        assertTrue(Files.isRegularFile(workspace.resolve("frontend/vite.config.js")));
        assertTrue(Files.isRegularFile(workspace.resolve("playwright.config.js")));
        assertEquals("1.0.0", metadata.path("templateVersion").asText());
        assertEquals(runId.toString(), metadata.path("runId").asText());
        assertEquals(64, metadata.path("templateChecksum").asText().length());
        assertEquals(1, metadata.path("preservedTests").size());
        assertEquals(sha256(sourceBefore), metadata.path("preservedTests").get(0).path("sha256").asText());

        handler.execute(runId, workspace, 2, null);

        assertEquals(new String(sourceBefore, StandardCharsets.UTF_8), Files.readString(workspace.resolve(AUTHORED_TEST)));
        assertEquals(new String(manifestBefore, StandardCharsets.UTF_8), Files.readString(workspace.resolve(".factory/test-manifest.json")));
        assertEquals(metadata, json().readTree(workspace.resolve(".factory/workspace.json").toFile()));
    }

    @Test
    void copiesAreIndependentAndHaveReproducibleTemplateChecksums() throws Exception {
        Path first = workspaceWithTest("first");
        Path second = workspaceWithTest("second");
        WorkspaceSetupStageHandler handler = handler(actualTemplate());

        handler.execute(UUID.randomUUID(), first, 1, null);
        String originalApp = Files.readString(first.resolve("frontend/src/App.jsx"));
        Files.writeString(first.resolve("frontend/src/App.jsx"), "changed in first run");
        handler.execute(UUID.randomUUID(), second, 1, null);

        assertEquals(originalApp, Files.readString(second.resolve("frontend/src/App.jsx")));
        assertNotEquals(Files.readString(first.resolve("frontend/src/App.jsx")), Files.readString(second.resolve("frontend/src/App.jsx")));
        assertEquals(json().readTree(first.resolve(".factory/workspace.json").toFile()).path("templateChecksum").asText(),
                json().readTree(second.resolve(".factory/workspace.json").toFile()).path("templateChecksum").asText());
    }

    @Test
    void rejectsTamperedE3aTestBeforeCopyingTemplate() throws Exception {
        Path workspace = workspaceWithTest("tampered");
        Files.writeString(workspace.resolve(AUTHORED_TEST), "altered after E3A");

        ApplicationFailure failure = assertThrows(ApplicationFailure.class,
                () -> handler(actualTemplate()).execute(UUID.randomUUID(), workspace, 1, null));

        assertEquals("TestArtifactVerificationFailed", failure.getType());
        assertFalse(Files.exists(workspace.resolve("backend/pom.xml")));
    }

    @Test
    void rejectsMissingAndMalformedE3aManifestsBeforeCopyingTemplate() throws Exception {
        Path workspace = temp.resolve("missing-manifest");
        Files.createDirectories(workspace);
        ApplicationFailure missing = assertThrows(ApplicationFailure.class,
                () -> handler(actualTemplate()).execute(UUID.randomUUID(), workspace, 1, null));
        assertEquals("TestManifestMissing", missing.getType());
        assertFalse(Files.exists(workspace.resolve("backend/pom.xml")));

        Path metadata = workspace.resolve(".factory");
        Files.createDirectories(metadata);
        Files.writeString(metadata.resolve("test-manifest.json"), "not valid JSON");
        ApplicationFailure malformed = assertThrows(ApplicationFailure.class,
                () -> handler(actualTemplate()).execute(UUID.randomUUID(), workspace, 1, null));
        assertEquals("TestArtifactVerificationFailed", malformed.getType());
        assertFalse(Files.exists(workspace.resolve("backend/pom.xml")));
    }

    @Test
    void preflightsAllPathsAndDoesNotOverwriteConflictingWorkspaceFiles() throws Exception {
        Path workspace = workspaceWithTest("conflict");
        Files.createDirectories(workspace.resolve("backend"));
        Files.writeString(workspace.resolve("backend/pom.xml"), "user-owned file");

        ApplicationFailure failure = assertThrows(ApplicationFailure.class,
                () -> handler(actualTemplate()).execute(UUID.randomUUID(), workspace, 1, null));

        assertEquals("WorkspaceTemplateConflict", failure.getType());
        assertEquals("user-owned file", Files.readString(workspace.resolve("backend/pom.xml")));
        assertFalse(Files.exists(workspace.resolve("frontend/package.json")), "preflight must fail before copying other template files");
        assertEquals(TEST_SOURCE, Files.readString(workspace.resolve(AUTHORED_TEST)));

        Path blockedParent = workspaceWithTest("blocked-parent");
        Files.writeString(blockedParent.resolve("frontend"), "not a directory");
        ApplicationFailure blocked = assertThrows(ApplicationFailure.class,
                () -> handler(actualTemplate()).execute(UUID.randomUUID(), blockedParent, 1, null));
        assertEquals("WorkspaceTemplateConflict", blocked.getType());
        assertFalse(Files.exists(blockedParent.resolve("README.md")), "parent conflicts must be caught before any files are copied");
    }

    @Test
    void rejectsUnsafeArtifactPathsAndSecretBearingTemplates() throws Exception {
        Path unsafeWorkspace = workspaceWithTest("unsafe");
        Persisted unsafeManifest = new Persisted("1.0", "1.0", List.of(),
                List.of(new Artifact("../escape.java", "BACKEND_UNIT", List.of("C1"), "RED", sha256(TEST_SOURCE.getBytes(StandardCharsets.UTF_8)))), 1, 0);
        json().writeValue(unsafeWorkspace.resolve(".factory/test-manifest.json").toFile(), unsafeManifest);
        ApplicationFailure pathFailure = assertThrows(ApplicationFailure.class,
                () -> handler(actualTemplate()).execute(UUID.randomUUID(), unsafeWorkspace, 1, null));
        assertEquals("TestArtifactVerificationFailed", pathFailure.getType());

        Path unsafeTemplate = temp.resolve("secret-template");
        copyTemplate(actualTemplate(), unsafeTemplate);
        Files.writeString(unsafeTemplate.resolve("local.env"), "OPENAI_API_KEY=sk-abcdefghijklmnopqrstuvwxyz123456");
        ApplicationFailure secretFailure = assertThrows(ApplicationFailure.class,
                () -> handler(unsafeTemplate).execute(UUID.randomUUID(), workspaceWithTest("secret"), 1, null));
        assertEquals("WorkspaceTemplateInvalid", secretFailure.getType());
    }

    private WorkspaceSetupStageHandler handler(Path template) {
        return new WorkspaceSetupStageHandler(json(), template.toAbsolutePath().normalize().toString());
    }

    private ObjectMapper json() {
        return new ObjectMapper();
    }

    private Path actualTemplate() {
        return Path.of("..", "templates", "crud-app").toAbsolutePath().normalize();
    }

    private Path workspaceWithTest(String name) throws Exception {
        Path workspace = temp.resolve(name);
        Path metadata = workspace.resolve(".factory");
        Files.createDirectories(metadata);
        Path test = workspace.resolve(AUTHORED_TEST);
        Files.createDirectories(test.getParent());
        Files.writeString(test, TEST_SOURCE);
        var artifact = new Artifact(AUTHORED_TEST, "BACKEND_INTEGRATION", List.of("C1"), "RED",
                sha256(TEST_SOURCE.getBytes(StandardCharsets.UTF_8)));
        json().writeValue(metadata.resolve("test-manifest.json").toFile(), new Persisted("1.0", "1.0", List.of(), List.of(artifact), 1, 0));
        return workspace;
    }

    private void copyTemplate(Path source, Path target) throws Exception {
        try (var paths = Files.walk(source)) {
            for (Path path : paths.toList()) {
                Path relative = source.relativize(path);
                Path destination = target.resolve(relative.toString());
                if (Files.isDirectory(path)) Files.createDirectories(destination);
                else Files.copy(path, destination);
            }
        }
    }

    private String sha256(byte[] value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
    }
}
