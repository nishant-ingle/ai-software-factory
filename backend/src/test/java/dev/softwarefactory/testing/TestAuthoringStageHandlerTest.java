package dev.softwarefactory.testing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.agents.AgentProfileLoader;
import dev.softwarefactory.backend.BackendApiContractWriter;
import dev.softwarefactory.planning.ImplementationPlan;
import dev.softwarefactory.testing.TestAuthoringManifest.Persisted;
import io.temporal.failure.ApplicationFailure;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TestAuthoringStageHandlerTest {
    @TempDir Path temp;

    @Test
    void readsE2bPlanWritesTestsAndManifestThenUsesCachedResponseOnRetry() throws Exception {
        Path workspace = workspaceWithPlan("run");
        AtomicInteger calls = new AtomicInteger();
        ObjectMapper json = new ObjectMapper();
        TestAuthoringStageHandler handler = handler(json, calls, TestAuthoringFixtures.manifest());

        var result = handler.execute(UUID.randomUUID(), workspace, 1, null);

        assertEquals(dev.softwarefactory.runs.RunContracts.Stage.TEST_AUTHORING, handler.stage());
        assertTrue(result.passed());
        assertTrue(result.summary().contains("expected initial RED"));
        assertTrue(result.summary().contains("no tests were executed"));
        assertTrue(result.summary().contains("backend/src/test/java/generated/app/book/BookContractIntegrationTest.java"));
        assertTrue(result.summary().contains(".factory/test-manifest.json"));
        assertEquals(1, calls.get());
        assertTrue(Files.readString(workspace.resolve("backend/src/test/java/generated/app/book/BookContractIntegrationTest.java"))
                .contains("request(HttpMethod.GET, \"/api/books\")"));
        assertTrue(Files.isRegularFile(workspace.resolve("frontend/src/factory-api-contract.test.js")));
        assertTrue(Files.isRegularFile(workspace.resolve("frontend/src/Library.test.jsx")));
        assertTrue(Files.isRegularFile(workspace.resolve("e2e/factory-generated-ui.spec.ts")));
        Persisted manifest = json.readValue(workspace.resolve(".factory/test-manifest.json").toFile(), Persisted.class);
        assertEquals(1, manifest.automatedCriteria());
        assertEquals(0, manifest.manualCriteria());
        assertEquals(4, manifest.tests().size());
        assertEquals(64, manifest.tests().getFirst().sha256().length());

        handler.execute(UUID.randomUUID(), workspace, 2, null);
        assertEquals(1, calls.get(), "activity retry reuses validated cached model output");
    }

    @Test
    void refusesToOverwriteExistingTestFileWithDifferentContents() throws Exception {
        Path workspace = workspaceWithPlan("conflict");
        Path target = workspace.resolve("backend/src/test/java/generated/app/book/BookContractIntegrationTest.java");
        Files.createDirectories(target.getParent());
        Files.writeString(target, "user-owned test file");
        TestAuthoringStageHandler handler = handler(new ObjectMapper(), new AtomicInteger(), TestAuthoringFixtures.manifest());

        ApplicationFailure failure = assertThrows(ApplicationFailure.class,
                () -> handler.execute(UUID.randomUUID(), workspace, 1, null));

        assertEquals("TestArtifactConflict", failure.getType());
        assertEquals("user-owned test file", Files.readString(target));
    }

    @Test
    void rejectsMissingPlanAndUnsafeAgentPathsBeforeWritingAnyTests() throws Exception {
        Path missing = temp.resolve("missing");
        Files.createDirectories(missing.resolve(".factory"));
        ApplicationFailure planError = assertThrows(ApplicationFailure.class,
                () -> handler(new ObjectMapper(), new AtomicInteger(), TestAuthoringFixtures.manifest())
                        .execute(UUID.randomUUID(), missing, 1, null));
        assertEquals("ValidatedPlanMissing", planError.getType());

        Path workspace = workspaceWithPlan("unsafe");
        var original = TestAuthoringFixtures.manifest();
        var bad = original.tests().stream().map(test -> test.path().startsWith("backend/")
                ? new TestAuthoringManifest.AuthoredTest("../../outside.java", test.kind(), test.criterionIds(), test.pageNames(),
                        test.apiChecks(), test.expectedInitialStatus(), test.contents()) : test).toList();
        ApplicationFailure pathError = assertThrows(ApplicationFailure.class,
                () -> handler(new ObjectMapper(), new AtomicInteger(), new TestAuthoringManifest("1.0", "1.0", original.criteria(), bad))
                        .execute(UUID.randomUUID(), workspace, 1, null));
        assertEquals("InvalidTestSuite", pathError.getType());
        assertFalse(Files.exists(temp.resolve("outside.java")));
        assertFalse(Files.exists(workspace.resolve("e2e/books.spec.ts")));
    }

    private TestAuthoringStageHandler handler(ObjectMapper json, AtomicInteger calls, TestAuthoringManifest output) throws Exception {
        Path root = temp.resolve("agent-profiles");
        Files.createDirectories(root.resolve("tester"));
        Files.writeString(root.resolve("tester/AGENTS.md"), "tester");
        Path shared = temp.resolve("shared.md");
        Files.writeString(shared, "shared");
        var agent = new TestAuthoringAgent((system, user) -> {
            calls.incrementAndGet();
            try { return json.writeValueAsString(output); } catch (Exception error) { throw new RuntimeException(error); }
        }, new AgentProfileLoader(root.toString(), shared.toString()), json);
        return new TestAuthoringStageHandler(json, agent);
    }

    private Path workspaceWithPlan(String name) throws Exception {
        Path workspace = temp.resolve(name);
        Path metadata = workspace.resolve(".factory");
        Files.createDirectories(metadata);
        ObjectMapper json = new ObjectMapper();
        var plan = TestAuthoringFixtures.plan();
        json.writeValue(metadata.resolve("plan.json").toFile(), plan);
        json.writeValue(metadata.resolve("api-contract.json").toFile(), new BackendApiContractWriter(json).create(plan));
        return workspace;
    }
}
