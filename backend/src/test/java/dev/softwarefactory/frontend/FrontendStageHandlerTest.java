package dev.softwarefactory.frontend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.agents.AgentProfileLoader;
import dev.softwarefactory.backend.BackendApiContractWriter;
import dev.softwarefactory.runs.RunContracts.Stage;
import dev.softwarefactory.runs.RunContracts.StageResult;
import io.temporal.failure.ApplicationFailure;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FrontendStageHandlerTest {
    @TempDir Path temp;

    @Test
    void generatesContractBoundSourcesPersistsHashesAndReusesResponseOnActivityRetry() throws Exception {
        UUID runId = UUID.randomUUID();
        Path workspace = workspace("success", runId);
        ObjectMapper json = new ObjectMapper();
        Probe probe = handler(json, List.of(passed(), passed()), GeneratedBookFrontendFixture.generatedFiles());

        StageResult first = probe.handler().execute(runId, workspace, 1, null);

        assertTrue(first.passed(), first.summary());
        assertEquals(Stage.FRONTEND, probe.handler().stage());
        assertTrue(first.summary().contains("App.jsx"));
        assertTrue(Files.isRegularFile(workspace.resolve(FrontendStageHandler.FRONTEND_MANIFEST)));
        assertTrue(Files.isRegularFile(workspace.resolve(FrontendStageHandler.RESPONSE_DIR + "/response-a1-r0.json")));
        assertEquals(apiClient(json), Files.readString(workspace.resolve(FrontendSourceValidator.API_CLIENT)));
        assertEquals(GeneratedBookFrontendFixture.componentTest(),
                Files.readString(workspace.resolve(GeneratedBookFrontendFixture.COMPONENT_TEST_PATH)));
        JsonNode manifest = json.readTree(workspace.resolve(FrontendStageHandler.FRONTEND_MANIFEST).toFile());
        assertTrue(manifest.path("lastBuild").path("passed").asBoolean());
        assertEquals(6, manifest.path("files").size());
        assertTrue(probe.request().get().contains("openApiContract"));
        assertTrue(probe.request().get().contains("prewrittenFrontendTests"));
        assertTrue(probe.request().get().contains("/api/books/{id}"));
        assertEquals(1, probe.agentCalls().get());

        StageResult retry = probe.handler().execute(runId, workspace, 1, null);

        assertTrue(retry.passed());
        assertEquals(1, probe.agentCalls().get(), "activity retry uses its cached validated response");
        assertEquals(2, probe.buildCalls().get());
    }

    @Test
    void repairsFailedFrontendChecksOnceAndPassesTheFailureContextBackToTheAgent() throws Exception {
        UUID runId = UUID.randomUUID();
        Path workspace = workspace("repair", runId);
        ObjectMapper json = new ObjectMapper();
        Probe probe = handler(json, List.of(
                new FrontendBuildResult(false, 1, 200, "npm ci && npm test && npm run build", "Library.test.jsx assertion failed", false),
                passed()), GeneratedBookFrontendFixture.generatedFiles());

        StageResult result = probe.handler().execute(runId, workspace, 1, null);

        assertTrue(result.passed());
        assertEquals(2, probe.agentCalls().get());
        assertEquals(2, probe.buildCalls().get());
        assertTrue(probe.request().get().contains("Library.test.jsx assertion failed"));
        assertTrue(probe.request().get().contains("failedCriterion"));
        assertTrue(Files.isRegularFile(workspace.resolve(FrontendStageHandler.RESPONSE_DIR + "/response-a1-r1.json")));
    }

    @Test
    void discardsAnUnchangedAuthoredTestEchoWithoutTouchingTheTestFile() throws Exception {
        UUID runId = UUID.randomUUID();
        Path workspace = workspace("test-echo", runId);
        Map<String, String> responseFiles = new java.util.LinkedHashMap<>(GeneratedBookFrontendFixture.generatedFiles());
        responseFiles.put(GeneratedBookFrontendFixture.COMPONENT_TEST_PATH, GeneratedBookFrontendFixture.componentTest());
        Probe probe = handler(new ObjectMapper(), List.of(passed()), responseFiles);

        StageResult result = probe.handler().execute(runId, workspace, 1, null);

        assertTrue(result.passed(), result.summary());
        assertEquals(GeneratedBookFrontendFixture.componentTest(),
                Files.readString(workspace.resolve(GeneratedBookFrontendFixture.COMPONENT_TEST_PATH)));
        JsonNode manifest = new ObjectMapper().readTree(workspace.resolve(FrontendStageHandler.FRONTEND_MANIFEST).toFile());
        assertFalse(manifest.path("files").toString().contains(GeneratedBookFrontendFixture.COMPONENT_TEST_PATH));
    }

    @Test
    void ignoresModelEchoesOfFactoryOwnedScaffoldFiles() throws Exception {
        UUID runId = UUID.randomUUID();
        Path workspace = workspace("factory-file-echo", runId);
        Map<String, String> responseFiles = new java.util.LinkedHashMap<>(GeneratedBookFrontendFixture.generatedFiles());
        responseFiles.put("frontend/src/CrudWorkspace.css", "/* model attempted to replace the factory scaffold */");
        ObjectMapper json = new ObjectMapper();
        Probe probe = handler(json, List.of(passed()), responseFiles);

        StageResult result = probe.handler().execute(runId, workspace, 1, null);

        assertTrue(result.passed(), result.summary());
        String expectedFactoryCss = new FrontendCrudScaffoldWriter(json)
                .create(GeneratedBookFrontendFixture.plan(), new BackendApiContractWriter(json)
                        .create(GeneratedBookFrontendFixture.plan()))
                .get("frontend/src/CrudWorkspace.css");
        assertEquals(expectedFactoryCss, Files.readString(workspace.resolve("frontend/src/CrudWorkspace.css")));
    }

    @Test
    void suppliesResponsiveFallbackCssWhenTheAgentImportsButOmitsItsStylesheet() throws Exception {
        UUID runId = UUID.randomUUID();
        Path workspace = workspace("missing-app-css", runId);
        Map<String, String> responseFiles = new java.util.LinkedHashMap<>(GeneratedBookFrontendFixture.generatedFiles());
        responseFiles.remove(GeneratedBookFrontendFixture.CSS_PATH);
        Probe probe = handler(new ObjectMapper(), List.of(passed()), responseFiles);

        StageResult result = probe.handler().execute(runId, workspace, 1, null);

        assertTrue(result.passed(), result.summary());
        String css = Files.readString(workspace.resolve(GeneratedBookFrontendFixture.CSS_PATH));
        assertTrue(css.contains("body { margin: 0"));
        assertTrue(css.contains("@media (max-width: 680px)"));
    }

    @Test
    void suppliesAContractBoundAppShellWhenTheModelReturnsOnlyAPlaceholder() throws Exception {
        UUID runId = UUID.randomUUID();
        Path workspace = workspace("placeholder-app", runId);
        Map<String, String> responseFiles = new java.util.LinkedHashMap<>(GeneratedBookFrontendFixture.generatedFiles());
        responseFiles.put(GeneratedBookFrontendFixture.APP_PATH,
                "export default function App() { return <main><h1>Generated application</h1></main>; }");
        Probe probe = handler(new ObjectMapper(), List.of(passed()), responseFiles);

        StageResult result = probe.handler().execute(runId, workspace, 1, null);

        assertTrue(result.passed(), result.summary());
        String app = Files.readString(workspace.resolve(GeneratedBookFrontendFixture.APP_PATH));
        assertTrue(app.contains("APP_CONFIG.pages.map"));
        assertTrue(app.contains("<CrudWorkspace />"));
        assertTrue(app.contains("{APP_CONFIG.appName}"));
        assertTrue(Files.isRegularFile(workspace.resolve("frontend/src/App.css")));
    }

    @Test
    void replacesAnAppThatShowsPageDescriptionsInsteadOfScreenNames() throws Exception {
        UUID runId = UUID.randomUUID();
        Path workspace = workspace("description-heading", runId);
        Map<String, String> responseFiles = new java.util.LinkedHashMap<>(GeneratedBookFrontendFixture.generatedFiles());
        responseFiles.put(GeneratedBookFrontendFixture.APP_PATH, """
                import { APP_CONFIG } from './crudConfig.js';
                import { CrudWorkspace } from './CrudWorkspace.jsx';
                export default function App() {
                  return <main><h1>{APP_CONFIG.appName}</h1>{APP_CONFIG.pages.map(page => <section key={page.name}>
                    <h2>{page.description}</h2><CrudWorkspace />
                  </section>)}</main>;
                }
                """);
        Probe probe = handler(new ObjectMapper(), List.of(passed()), responseFiles);

        StageResult result = probe.handler().execute(runId, workspace, 1, null);

        assertTrue(result.passed(), result.summary());
        String app = Files.readString(workspace.resolve(GeneratedBookFrontendFixture.APP_PATH));
        assertTrue(app.contains("<h2 id={`app-page-heading-${index}`}>{page.name}</h2>"));
        assertTrue(app.contains("{page.description}"));
    }

    @Test
    void reportsBuildFailureWhenTheRepairBudgetIsExhausted() throws Exception {
        UUID runId = UUID.randomUUID();
        Path workspace = workspace("failed", runId);
        ObjectMapper json = new ObjectMapper();
        Probe probe = handler(json, List.of(
                new FrontendBuildResult(false, 1, 100, "npm run build", "Still failing", false),
                new FrontendBuildResult(false, 1, 100, "npm run build", "Still failing after repair", false)),
                GeneratedBookFrontendFixture.generatedFiles());

        StageResult result = probe.handler().execute(runId, workspace, 1, null);

        assertFalse(result.passed());
        assertEquals("FRONTEND", result.owner());
        assertEquals("Generated frontend tests and production build must pass.", result.failedCriterion());
        assertTrue(result.summary().contains(GeneratedBookFrontendFixture.APP_PATH));
        assertEquals(2, probe.agentCalls().get());
        JsonNode manifest = json.readTree(workspace.resolve(FrontendStageHandler.FRONTEND_MANIFEST).toFile());
        assertFalse(manifest.path("lastBuild").path("passed").asBoolean());
    }

    @Test
    void rejectsTamperedFrontendTestsAndUnsuccessfulBackendBeforeCallingTheAgent() throws Exception {
        UUID runId = UUID.randomUUID();
        Path tampered = workspace("tampered", runId);
        Files.writeString(tampered.resolve(GeneratedBookFrontendFixture.COMPONENT_TEST_PATH), "changed");
        ObjectMapper json = new ObjectMapper();
        Probe probe = handler(json, List.of(), GeneratedBookFrontendFixture.generatedFiles());
        ApplicationFailure changed = assertThrows(ApplicationFailure.class,
                () -> probe.handler().execute(runId, tampered, 1, null));
        assertEquals("FrontendTestsInvalid", changed.getType());
        assertEquals(0, probe.agentCalls().get());

        UUID missingBackendRun = UUID.randomUUID();
        Path missingBackend = workspace("backend-missing", missingBackendRun);
        Files.delete(missingBackend.resolve(FrontendStageHandler.BACKEND_MANIFEST));
        ApplicationFailure prerequisite = assertThrows(ApplicationFailure.class,
                () -> probe.handler().execute(missingBackendRun, missingBackend, 1, null));
        assertEquals("FrontendBackendPrerequisiteInvalid", prerequisite.getType());
    }

    @Test
    void refusesToOverwriteUntrackedTemplateOrModelOwnedFiles() throws Exception {
        UUID runId = UUID.randomUUID();
        Path workspace = workspace("conflict", runId);
        Path app = workspace.resolve(GeneratedBookFrontendFixture.APP_PATH);
        Files.createDirectories(app.getParent());
        Files.writeString(app, "user-owned source");
        Probe probe = handler(new ObjectMapper(), List.of(passed()), GeneratedBookFrontendFixture.generatedFiles());

        ApplicationFailure failure = assertThrows(ApplicationFailure.class,
                () -> probe.handler().execute(runId, workspace, 1, null));

        assertEquals("FrontendOutputRejected", failure.getType());
        assertEquals("user-owned source", Files.readString(app));
    }

    private Probe handler(ObjectMapper json, List<FrontendBuildResult> results, Map<String, String> generatedFiles) {
        Path profileRoot = temp.resolve("profiles");
        try {
            Files.createDirectories(profileRoot.resolve("frontend"));
            Files.writeString(profileRoot.resolve("frontend/AGENTS.md"), "Frontend role profile loaded by test.");
            Path shared = temp.resolve("shared.md");
            Files.writeString(shared, "Shared agent rules loaded by test.");
            String response = json.writeValueAsString(new FrontendGeneration("1.0", generatedFiles.entrySet().stream()
                    .map(entry -> new FrontendGeneration.GeneratedFile(entry.getKey(), entry.getValue())).toList()));
            AtomicInteger agentCalls = new AtomicInteger();
            AtomicInteger buildCalls = new AtomicInteger();
            AtomicReference<String> request = new AtomicReference<>();
            FrontendAgent agent = new FrontendAgent((system, user) -> {
                agentCalls.incrementAndGet();
                request.set(user);
                return response;
            }, new AgentProfileLoader(profileRoot.toString(), shared.toString()), json);
            FrontendBuildRunner builds = workspace -> {
                int index = buildCalls.getAndIncrement();
                return index < results.size() ? results.get(index) : passed();
            };
            FrontendStageHandler stage = new FrontendStageHandler(json, agent, new BackendApiContractWriter(json),
                    new FrontendApiClientWriter(json), new FrontendCrudScaffoldWriter(json),
                    new FrontendSourceValidator(), builds, 1);
            return new Probe(stage, agentCalls, buildCalls, request);
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private Path workspace(String name, UUID runId) throws Exception {
        Path root = temp.resolve(name);
        FrontendWorkspaceFixture.prepare(root, runId, new ObjectMapper());
        Files.createDirectories(root.resolve("frontend/src"));
        Files.copy(Path.of("..", "templates", "crud-app", "frontend", "src", "App.jsx").toAbsolutePath(),
                root.resolve(GeneratedBookFrontendFixture.APP_PATH));
        return root;
    }

    private String apiClient(ObjectMapper json) {
        var plan = GeneratedBookFrontendFixture.plan();
        return new FrontendApiClientWriter(json).create(new BackendApiContractWriter(json).create(plan));
    }

    private FrontendBuildResult passed() {
        return new FrontendBuildResult(true, 0, 317, "npm ci && npm run test:run && npm run build", "All checks passed.", false);
    }

    private record Probe(FrontendStageHandler handler, AtomicInteger agentCalls, AtomicInteger buildCalls,
            AtomicReference<String> request) {}
}
