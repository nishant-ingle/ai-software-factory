package dev.softwarefactory.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.agents.AgentProfileLoader;
import dev.softwarefactory.runs.RunContracts.Stage;
import dev.softwarefactory.runs.RunContracts.StageResult;
import io.temporal.failure.ApplicationFailure;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BackendStageHandlerTest {
    @TempDir Path temp;

    @Test
    void generatesContractAndBackendFromPlanAndTestsThenReusesCachedResponseOnRetry() throws Exception {
        UUID runId = UUID.randomUUID();
        Path workspace = workspace("complete", runId);
        ObjectMapper json = new ObjectMapper();
        AtomicInteger agentCalls = new AtomicInteger();
        AtomicInteger buildCalls = new AtomicInteger();
        AtomicReference<String> request = new AtomicReference<>();
        BackendStageHandler handler = configuredHandler(json, agentCalls, buildCalls, request, List.of(
                new BackendBuildResult(true, 0, 317, "mvn -B -f backend/pom.xml test", "Maven test passed.", false),
                new BackendBuildResult(true, 0, 289, "mvn -B -f backend/pom.xml test", "Maven test passed.", false)));

        StageResult result = handler.execute(runId, workspace, 1, null);

        assertEquals(Stage.BACKEND, handler.stage());
        assertTrue(result.passed());
        assertTrue(result.summary().contains("passed in 317 ms"));
        assertTrue(result.summary().contains("BookController.java"));
        JsonNode contract = json.readTree(workspace.resolve(BackendStageHandler.CONTRACT).toFile());
        assertEquals("3.0.3", contract.path("openapi").asText());
        assertTrue(contract.path("paths").get("/api/books").has("get"));
        assertTrue(contract.path("paths").get("/api/books").has("post"));
        assertTrue(contract.path("paths").get("/api/books/{id}").has("put"));
        assertEquals(2, contract.path("components").path("schemas").path("BookInput").path("required").size());
        assertTrue(Files.isRegularFile(workspace.resolve(BackendStageHandler.BACKEND_MANIFEST)));
        assertTrue(Files.isRegularFile(workspace.resolve(BackendStageHandler.RESPONSE_DIR + "/response-a1-r0.json")));
        assertEquals(GeneratedBookFixture.integrationTest(), Files.readString(workspace.resolve(GeneratedBookFixture.TEST_PATH)));
        assertEquals(1, agentCalls.get());
        assertEquals(1, buildCalls.get());
        assertTrue(request.get().contains("openApiContract"));
        assertTrue(request.get().contains("prewrittenBackendTests"));
        assertTrue(request.get().contains("supportsCrudAndRejectsInvalidInput"));

        StageResult retried = handler.execute(runId, workspace, 1, null);
        assertTrue(retried.passed());
        assertEquals(1, agentCalls.get(), "activity retry uses the cached validated agent response");
        assertEquals(2, buildCalls.get(), "the build is repeated after activity retry");
    }

    @Test
    void discardsAttemptsToRewriteAnAuthoredTestAndKeepsTheOriginalFile() throws Exception {
        UUID runId = UUID.randomUUID();
        Path workspace = workspace("test-echo", runId);
        ObjectMapper json = new ObjectMapper();
        AtomicInteger agentCalls = new AtomicInteger();
        AtomicInteger buildCalls = new AtomicInteger();
        AtomicReference<String> request = new AtomicReference<>();
        BackendStageHandler handler = configuredHandler(json, agentCalls, buildCalls, request,
                List.of(new BackendBuildResult(true, 0, 100, "mvn -B -f backend/pom.xml test", "Maven test passed.", false)), true);

        StageResult result = handler.execute(runId, workspace, 1, null);

        assertTrue(result.passed());
        assertEquals(1, buildCalls.get());
        assertEquals(GeneratedBookFixture.integrationTest(), Files.readString(workspace.resolve(GeneratedBookFixture.TEST_PATH)));
        JsonNode backendManifest = json.readTree(workspace.resolve(BackendStageHandler.BACKEND_MANIFEST).toFile());
        assertFalse(backendManifest.toString().contains("src/test/java"));
    }

    @Test
    void keepsPreviousImplementationWhenRepairOnlyEchoesAProtectedTest() throws Exception {
        UUID runId = UUID.randomUUID();
        Path workspace = workspace("repair-test-echo", runId);
        ObjectMapper json = new ObjectMapper();
        AtomicInteger agentCalls = new AtomicInteger();
        AtomicInteger buildCalls = new AtomicInteger();
        Path agents = temp.resolve("repair-echo-profiles");
        Files.createDirectories(agents.resolve("backend"));
        Files.writeString(agents.resolve("backend/AGENTS.md"), "Backend role profile loaded by test.");
        Path shared = temp.resolve("repair-echo-shared.md");
        Files.writeString(shared, "Shared agent rules loaded by test.");
        String implementation = json.writeValueAsString(new BackendGeneration("1.0",
                GeneratedBookFixture.generatedAgentFiles().entrySet().stream()
                        .map(entry -> new BackendGeneration.GeneratedFile(entry.getKey(), entry.getValue())).toList()));
        String testEcho = json.writeValueAsString(new BackendGeneration("1.0", List.of(
                new BackendGeneration.GeneratedFile(GeneratedBookFixture.TEST_PATH, "agent echo of protected test"))));
        BackendAgent agent = new BackendAgent((system, user) ->
                agentCalls.getAndIncrement() == 0 ? implementation : testEcho,
                new AgentProfileLoader(agents.toString(), shared.toString()), json);
        BackendBuildRunner builds = root -> buildCalls.getAndIncrement() == 0
                ? new BackendBuildResult(false, 1, 150, "mvn -B -f backend/pom.xml test", "Test compilation failed", false)
                : new BackendBuildResult(true, 0, 200, "mvn -B -f backend/pom.xml test", "Maven test passed.", false);
        BackendStageHandler handler = new BackendStageHandler(json, agent, new BackendApiContractWriter(json),
                new BackendMigrationWriter(), new BackendRepositoryWriter(), new BackendCatalogSeedData(), new BackendSourceValidator(),
                new BackendExceptionHandlerWriter(), builds, 1);

        StageResult result = handler.execute(runId, workspace, 1, null);

        assertTrue(result.passed());
        assertEquals(2, agentCalls.get());
        assertEquals(2, buildCalls.get());
        assertEquals(GeneratedBookFixture.integrationTest(), Files.readString(workspace.resolve(GeneratedBookFixture.TEST_PATH)));
    }

    @Test
    void repairsFailedMavenCheckOnceAndPassesFailureDetailsBackToAgent() throws Exception {
        UUID runId = UUID.randomUUID();
        Path workspace = workspace("repair", runId);
        ObjectMapper json = new ObjectMapper();
        AtomicInteger agentCalls = new AtomicInteger();
        AtomicInteger buildCalls = new AtomicInteger();
        AtomicReference<String> request = new AtomicReference<>();
        BackendStageHandler handler = configuredHandler(json, agentCalls, buildCalls, request, List.of(
                new BackendBuildResult(false, 1, 150, "mvn -B -f backend/pom.xml test", "Compilation failed in BookService.java", false),
                new BackendBuildResult(true, 0, 200, "mvn -B -f backend/pom.xml test", "Maven test passed.", false)));

        StageResult result = handler.execute(runId, workspace, 1, null);

        assertTrue(result.passed());
        assertEquals(2, agentCalls.get());
        assertEquals(2, buildCalls.get());
        assertTrue(request.get().contains("Compilation failed in BookService.java"));
        assertTrue(request.get().contains("failedCriterion"));
        JsonNode manifest = json.readTree(workspace.resolve(BackendStageHandler.BACKEND_MANIFEST).toFile());
        assertTrue(manifest.path("lastBuild").path("passed").asBoolean());
        assertTrue(Files.isRegularFile(workspace.resolve(BackendStageHandler.RESPONSE_DIR + "/response-a1-r1.json")));
    }

    @Test
    void returnsBuildFailureAfterTheConfiguredRepairLimit() throws Exception {
        UUID runId = UUID.randomUUID();
        Path workspace = workspace("failed-build", runId);
        ObjectMapper json = new ObjectMapper();
        AtomicInteger agentCalls = new AtomicInteger();
        AtomicInteger buildCalls = new AtomicInteger();
        AtomicReference<String> request = new AtomicReference<>();
        BackendStageHandler handler = configuredHandler(json, agentCalls, buildCalls, request, List.of(
                new BackendBuildResult(false, 1, 150, "mvn -B -f backend/pom.xml test", "Still failing", false),
                new BackendBuildResult(false, 1, 160, "mvn -B -f backend/pom.xml test", "Still failing after repair", false)));

        StageResult result = handler.execute(runId, workspace, 1, null);

        assertFalse(result.passed());
        assertEquals("BACKEND", result.owner());
        assertEquals("Generated backend Maven tests must pass.", result.failedCriterion());
        assertEquals(2, agentCalls.get());
        assertEquals(2, buildCalls.get());
    }

    @Test
    void rejectsTamperedE3aTestBeforeCallingAgent() throws Exception {
        UUID runId = UUID.randomUUID();
        Path workspace = workspace("tampered", runId);
        Files.writeString(workspace.resolve(GeneratedBookFixture.TEST_PATH), "changed by someone");
        AtomicInteger calls = new AtomicInteger();
        BackendStageHandler handler = configuredHandler(new ObjectMapper(), calls, new AtomicInteger(), new AtomicReference<>(), List.of());

        ApplicationFailure failure = assertThrows(ApplicationFailure.class,
                () -> handler.execute(runId, workspace, 1, null));

        assertEquals("BackendTestsInvalid", failure.getType());
        assertEquals(0, calls.get());
    }

    @Test
    void rejectsUntrackedConflictingBackendFileAndNeverTouchesFrontendOrTestPaths() throws Exception {
        UUID runId = UUID.randomUUID();
        Path workspace = workspace("conflict", runId);
        Path controller = workspace.resolve("backend/src/main/java/generated/app/book/BookController.java");
        Files.createDirectories(controller.getParent());
        Files.writeString(controller, "user-owned source");
        AtomicInteger calls = new AtomicInteger();
        BackendStageHandler handler = configuredHandler(new ObjectMapper(), calls, new AtomicInteger(), new AtomicReference<>(), List.of());

        ApplicationFailure failure = assertThrows(ApplicationFailure.class,
                () -> handler.execute(runId, workspace, 1, null));

        assertEquals("BackendOutputRejected", failure.getType());
        assertEquals("user-owned source", Files.readString(controller));
        assertFalse(Files.exists(workspace.resolve("frontend/src/generated.js")));
    }

    private BackendStageHandler configuredHandler(ObjectMapper json, AtomicInteger agentCalls, AtomicInteger buildCalls,
            AtomicReference<String> lastRequest, List<BackendBuildResult> buildResults) {
        return configuredHandler(json, agentCalls, buildCalls, lastRequest, buildResults, false);
    }

    private BackendStageHandler configuredHandler(ObjectMapper json, AtomicInteger agentCalls, AtomicInteger buildCalls,
            AtomicReference<String> lastRequest, List<BackendBuildResult> buildResults, boolean echoAuthoredTest) {
        Path agents = temp.resolve("profiles");
        try {
            Files.createDirectories(agents.resolve("backend"));
            Files.writeString(agents.resolve("backend/AGENTS.md"), "Backend role profile loaded by test.");
            Path shared = temp.resolve("shared.md");
            Files.writeString(shared, "Shared agent rules loaded by test.");
            List<BackendGeneration.GeneratedFile> generatedFiles = new java.util.ArrayList<>(GeneratedBookFixture.generatedAgentFiles().entrySet().stream()
                    .map(entry -> new BackendGeneration.GeneratedFile(entry.getKey(), entry.getValue())).toList());
            if (echoAuthoredTest) generatedFiles.add(new BackendGeneration.GeneratedFile(
                    GeneratedBookFixture.TEST_PATH, "agent attempt to rewrite a protected integration test"));
            String response = json.writeValueAsString(new BackendGeneration("1.0", generatedFiles));
            BackendAgent agent = new BackendAgent((system, user) -> {
                agentCalls.incrementAndGet();
                lastRequest.set(user);
                try { return response; } catch (Exception error) { throw new RuntimeException(error); }
            }, new AgentProfileLoader(agents.toString(), shared.toString()), json);
            BackendBuildRunner builds = root -> {
                int index = buildCalls.getAndIncrement();
                return index < buildResults.size() ? buildResults.get(index)
                        : new BackendBuildResult(false, 1, 100, "mvn test", "No build result configured", false);
            };
            return new BackendStageHandler(json, agent, new BackendApiContractWriter(json), new BackendMigrationWriter(),
                    new BackendRepositoryWriter(), new BackendCatalogSeedData(), new BackendSourceValidator(),
                    new BackendExceptionHandlerWriter(), builds, 1);
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private Path workspace(String name, UUID runId) throws Exception {
        Path workspace = temp.resolve(name);
        Path metadata = workspace.resolve(".factory");
        Files.createDirectories(metadata);
        ObjectMapper json = new ObjectMapper();
        var plan = GeneratedBookFixture.plan();
        json.writeValue(metadata.resolve("plan.json").toFile(), plan);
        json.writeValue(metadata.resolve("api-contract.json").toFile(), new BackendApiContractWriter(json).create(plan));
        json.writeValue(metadata.resolve("workspace.json").toFile(), Map.of("schemaVersion", "1.0", "runId", runId.toString()));
        Files.writeString(metadata.resolve("test-manifest.json"), GeneratedBookFixture.testManifestJson());
        Path test = workspace.resolve(GeneratedBookFixture.TEST_PATH);
        Files.createDirectories(test.getParent());
        Files.writeString(test, GeneratedBookFixture.integrationTest());
        return workspace;
    }
}
