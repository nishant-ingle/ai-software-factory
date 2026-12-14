package dev.softwarefactory.frontend;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.backend.BackendApiContractWriter;
import dev.softwarefactory.planning.ImplementationPlan;
import dev.softwarefactory.runs.GenerationStageHandler;
import dev.softwarefactory.runs.RunContracts.Stage;
import dev.softwarefactory.runs.RunContracts.StageResult;
import dev.softwarefactory.testing.TestAuthoringManifest.Artifact;
import dev.softwarefactory.testing.TestAuthoringManifest.Persisted;
import io.temporal.failure.ApplicationFailure;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Executes E3B-S3 in the run workspace and leaves hash-bound frontend/build artifacts. */
@Component
public class FrontendStageHandler implements GenerationStageHandler {
    static final String PLAN = ".factory/plan.json";
    static final String CONTRACT = ".factory/api-contract.json";
    static final String TEST_MANIFEST = ".factory/test-manifest.json";
    static final String BACKEND_MANIFEST = ".factory/backend-manifest.json";
    static final String FRONTEND_MANIFEST = ".factory/frontend-manifest.json";
    static final String RESPONSE_DIR = ".factory/frontend-agent-responses";
    private static final String WORKSPACE = ".factory/workspace.json";
    private static final String BUILD_LOG = ".factory/frontend-build.log";
    private static final Pattern SHA256 = Pattern.compile("[a-fA-F0-9]{64}");
    private static final Pattern CSS_IMPORT = Pattern.compile("(?m)\\bimport\\s+['\"]([^'\"]+\\.css)['\"]");
    private static final Set<String> FRONTEND_TEST_KINDS = Set.of("FRONTEND_API", "FRONTEND_COMPONENT");
    private static final String DEFAULT_APP_SHELL_CSS = """
            :root { font-family: Inter, ui-sans-serif, system-ui, sans-serif; color: #17211d; background: #f4f6f1; font-synthesis: none; }
            * { box-sizing: border-box; }
            body { margin: 0; min-width: 320px; min-height: 100vh; }
            main { width: min(1120px, calc(100% - 40px)); margin: 0 auto; padding: 48px 0 72px; }
            h1, h2, h3, p { margin-top: 0; }
            button, input { font: inherit; }
            button { cursor: pointer; }
            button:focus-visible, input:focus-visible { outline: 3px solid #6c91ff; outline-offset: 2px; }
            .app-header { max-width: 760px; padding-bottom: 30px; border-bottom: 1px solid #dfe5dc; }
            .app-header > p:last-child { color: #5d6a64; line-height: 1.6; }
            .app-eyebrow { margin-bottom: 10px; color: #39765c; font-size: .72rem; font-weight: 800; letter-spacing: .14em; }
            .app-navigation { display: flex; flex-wrap: wrap; gap: 9px; margin: 22px 0 30px; }
            .app-navigation a { padding: 8px 12px; border: 1px solid #dfe5dc; border-radius: 999px; background: #fff; color: #245f45; font-size: .88rem; font-weight: 650; text-decoration: none; }
            .app-navigation a:focus-visible { outline: 3px solid #6c91ff; outline-offset: 2px; }
            .planned-page { margin: 24px 0; scroll-margin-top: 20px; }
            .planned-page > p { color: #5d6a64; line-height: 1.55; }
            @media (max-width: 680px) { main { width: min(100% - 24px, 1120px); padding-top: 28px; } }
            """;
    private static final String TEMPLATE_APP = """
            export default function App() {
              return (
                <main>
                  <h1>Generated application</h1>
                  <p>Application views are generated from the confirmed requirements.</p>
                </main>
              );
            }
            """;
    private static final String FALLBACK_APP_SHELL = """
            import { APP_CONFIG } from './crudConfig.js';
            import { CrudWorkspace } from './CrudWorkspace.jsx';
            import './App.css';

            export default function App() {
              return (
                <main className="app-shell">
                  <header className="app-header">
                    <p className="app-eyebrow">PERSONAL WORKSPACE</p>
                    <h1>{APP_CONFIG.appName}</h1>
                    <p>{APP_CONFIG.purpose}</p>
                  </header>
                  <nav className="app-navigation" aria-label="App pages">
                    {APP_CONFIG.pages.map((page, index) => (
                      <a key={page.name} href={`#app-page-${index}`}>{page.name}</a>
                    ))}
                  </nav>
                  <div className="planned-pages">
                    {APP_CONFIG.pages.map((page, index) => (
                      <section id={`app-page-${index}`} className="planned-page" key={page.name}
                        aria-labelledby={`app-page-heading-${index}`}>
                        <h2 id={`app-page-heading-${index}`}>{page.name}</h2>
                        <p>{page.description}</p>
                        {index === 0 && <CrudWorkspace />}
                      </section>
                    ))}
                  </div>
                </main>
              );
            }
            """;

    private final ObjectMapper json;
    private final FrontendAgent agent;
    private final BackendApiContractWriter contracts;
    private final FrontendApiClientWriter apiClients;
    private final FrontendCrudScaffoldWriter crudScaffolds;
    private final FrontendSourceValidator sourceValidator;
    private final FrontendBuildRunner builds;
    private final int maxBuildRepairs;

    public FrontendStageHandler(ObjectMapper json, FrontendAgent agent, BackendApiContractWriter contracts,
            FrontendApiClientWriter apiClients, FrontendCrudScaffoldWriter crudScaffolds,
            FrontendSourceValidator sourceValidator, FrontendBuildRunner builds,
            @Value("${factory.frontend.max-build-repairs:1}") int maxBuildRepairs) {
        this.json = json;
        this.agent = agent;
        this.contracts = contracts;
        this.apiClients = apiClients;
        this.crudScaffolds = crudScaffolds;
        this.sourceValidator = sourceValidator;
        this.builds = builds;
        this.maxBuildRepairs = Math.max(0, Math.min(2, maxBuildRepairs));
    }

    @Override
    public Stage stage() {
        return Stage.FRONTEND;
    }

    @Override
    public StageResult execute(UUID runId, Path workspace, int attempt, StageResult repairContext) {
        Path root = safeWorkspace(workspace);
        verifyWorkspaceMetadata(root, runId);
        PlanFile planFile = readPlan(root);
        ImplementationPlan plan = planFile.plan();
        if (plan.blockers() != null && !plan.blockers().isEmpty()) {
            throw rejected("Frontend generation cannot start while the validated plan has blocking items.", "FrontendPlanBlocked");
        }
        if (plan.pages() == null || plan.pages().isEmpty()) {
            throw rejected("Frontend generation requires at least one planned page.", "FrontendPlanInvalid");
        }
        TestInputs tests = readFrontendTests(root);

        byte[] contractBytes;
        JsonNode contractNode;
        String apiClient;
        try {
            Path contractPath = resolve(root, CONTRACT);
            rejectSymlinkPath(root, contractPath);
            contractBytes = Files.readAllBytes(contractPath);
            contractNode = json.readTree(contractBytes);
            if (!contracts.create(plan).equals(contractNode)) throw new IOException("contract differs from validated plan");
            apiClient = apiClients.create(contractNode);
        } catch (Exception error) {
            throw rejected("Frontend generation requires E2B's shared OpenAPI contract matching the validated plan.",
                    "FrontendContractInvalid");
        }
        String contractHash = sha256(contractBytes);
        verifyBackendComplete(root, planFile.hash(), contractHash);

        Map<String, String> factoryFiles;
        try {
            factoryFiles = new LinkedHashMap<>(crudScaffolds.create(plan, contractNode));
            factoryFiles.put(FrontendSourceValidator.API_CLIENT, apiClient);
        } catch (IllegalArgumentException error) {
            throw rejected("The validated plan cannot produce its contract-bound frontend CRUD workspace.",
                    "FrontendScaffoldInvalid");
        }

        FrontendState state = readFrontendState(root, planFile.hash(), contractHash);
        Map<String, String> agentInput = withFactoryOwnedFiles(state.files(), factoryFiles);
        int repairNumber = 0;
        Set<String> changedDuringExecution = new LinkedHashSet<>();
        StageResult context = repairContext;
        FrontendBuildResult build;
        do {
            FrontendGeneration generation = readOrGenerate(root, attempt, repairNumber, plan, contractNode,
                    tests.sources(), agentInput, context);
            generation = withoutEchoedTestsAndFactoryFiles(generation);
            generation = ensureRequiredAppShell(generation);
            generation = ensureImportedStylesheets(generation, agentInput, root);
            Map<String, String> merged = agentInput;
            List<String> changedPaths;
            try {
                sourceValidator.validateDelta(generation.files());
                merged = sourceValidator.merge(agentInput, generation.files());
                Map<String, String> modelFiles = withoutFactoryFiles(merged, factoryFiles.keySet());
                sourceValidator.validateComplete(plan, merged, modelFiles, apiClient, factoryFiles);
                Map<String, String> previousFiles = state.files();
                changedPaths = merged.entrySet().stream()
                        .filter(entry -> !java.util.Objects.equals(previousFiles.get(entry.getKey()), entry.getValue()))
                        .map(Map.Entry::getKey).sorted().toList();
                changedDuringExecution.addAll(changedPaths);
            } catch (IllegalArgumentException error) {
                if (repairNumber < maxBuildRepairs) {
                    repairNumber++;
                    agentInput = merged;
                    context = new StageResult(false, "Frontend source validation failed: " + safeDetail(error.getMessage()),
                            "FRONTEND", "Generated frontend must cover the plan and pass its authored tests.");
                    continue;
                }
                throw rejected("Frontend agent output failed source or contract validation: " + safeDetail(error.getMessage()),
                        "FrontendOutputRejected");
            }

            try {
                preflightWrites(root, merged, state.files());
                writeSources(root, merged);
            } catch (IllegalArgumentException error) {
                throw rejected("Frontend agent output failed source-path validation: " + safeDetail(error.getMessage()),
                        "FrontendOutputRejected");
            } catch (IOException error) {
                throw ApplicationFailure.newFailure("Validated frontend source files could not be written to the run workspace.",
                        "FrontendWriteFailure");
            }
            verifyTestsUnchanged(root, tests.artifacts());
            state = new FrontendState(merged, state.manifest());
            build = builds.run(root);
            state = saveState(root, state.files(), planFile.hash(), contractHash, build);
            if (build.passed()) {
                return new StageResult(true, "Generated " + state.files().size() + " frontend source files; this pass changed: "
                        + String.join(", ", changedDuringExecution) + ". Shared contract: " + CONTRACT + ". " + build.command()
                        + " passed in " + build.durationMillis() + " ms. Build log: " + BUILD_LOG + "; source hashes: "
                        + FRONTEND_MANIFEST + ".", null, null);
            }
            if (repairNumber >= maxBuildRepairs) break;
            repairNumber++;
            agentInput = state.files();
            context = new StageResult(false, build.details(), "FRONTEND", "Generated frontend tests and production build must pass.");
        } while (true);

        return new StageResult(false, "Frontend source was generated; changed files: " + String.join(", ", changedDuringExecution)
                + ". " + build.command() + " failed with exit code "
                + build.exitCode() + (build.timedOut() ? " after timeout" : "") + ". The bounded build log is " + BUILD_LOG
                + ". Last generated paths and hashes are recorded in " + FRONTEND_MANIFEST + ". Details: "
                + safeDetail(build.details()), "FRONTEND", "Generated frontend tests and production build must pass.");
    }

    private Path safeWorkspace(Path workspace) {
        try {
            if (Files.isSymbolicLink(workspace)) throw new IOException("workspace symlink");
            Path root = workspace.toRealPath();
            if (!Files.isDirectory(root)) throw new IOException("workspace directory missing");
            return root;
        } catch (IOException error) {
            throw rejected("Frontend run workspace is missing or unsafe.", "FrontendWorkspaceMissing");
        }
    }

    private void verifyWorkspaceMetadata(Path root, UUID runId) {
        Path metadata = resolve(root, WORKSPACE);
        try {
            rejectSymlinkPath(root, metadata);
            JsonNode workspace = json.readTree(metadata.toFile());
            if (!"1.0".equals(workspace.path("schemaVersion").asText())
                    || !runId.toString().equals(workspace.path("runId").asText())) {
                throw new IOException("workspace metadata does not match this run");
            }
        } catch (Exception error) {
            throw rejected("Frontend generation requires valid E3B-S1 workspace metadata for this run.",
                    "FrontendWorkspaceMetadataInvalid");
        }
    }

    private PlanFile readPlan(Path root) {
        Path file = resolve(root, PLAN);
        try {
            rejectSymlinkPath(root, file);
            byte[] contents = Files.readAllBytes(file);
            ImplementationPlan plan = json.readerFor(ImplementationPlan.class)
                    .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(contents);
            if (!"1.0".equals(plan.schemaVersion()) || plan.appName() == null || plan.entities() == null
                    || plan.entities().isEmpty() || plan.apiOperations() == null || plan.apiOperations().isEmpty()
                    || plan.pages() == null) {
                throw new IOException("plan schema or required data missing");
            }
            return new PlanFile(plan, sha256(contents));
        } catch (Exception error) {
            throw rejected("Frontend generation requires a valid E2B .factory/plan.json artifact.", "FrontendPlanInvalid");
        }
    }

    private TestInputs readFrontendTests(Path root) {
        Path manifestPath = resolve(root, TEST_MANIFEST);
        Map<String, String> sources = new LinkedHashMap<>();
        List<Artifact> verified = new ArrayList<>();
        try {
            rejectSymlinkPath(root, manifestPath);
            Persisted manifest = json.readerFor(Persisted.class).with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                    .readValue(manifestPath.toFile());
            if (!"1.0".equals(manifest.schemaVersion()) || manifest.tests() == null || manifest.tests().isEmpty()) {
                throw new IOException("invalid E3A manifest");
            }
            for (Artifact artifact : manifest.tests()) {
                if (artifact == null || artifact.path() == null || !safeRelativePath(artifact.path())
                        || !SHA256.matcher(artifact.sha256() == null ? "" : artifact.sha256()).matches()) {
                    throw new IOException("invalid artifact record");
                }
                Path source = resolve(root, artifact.path());
                rejectSymlinkPath(root, source);
                if (!Files.isRegularFile(source)) throw new IOException("test file missing");
                byte[] contents = Files.readAllBytes(source);
                String hash = sha256(contents);
                if (!hash.equalsIgnoreCase(artifact.sha256())) throw new IOException("test checksum mismatch");
                if (FRONTEND_TEST_KINDS.contains(artifact.kind())) {
                    if (!artifact.path().startsWith("frontend/src/")
                            || !artifact.path().matches(".*\\.(test|spec)\\.(js|jsx|ts|tsx)$")) {
                        throw new IOException("frontend test path does not match its kind");
                    }
                    sources.put(artifact.path(), new String(contents, StandardCharsets.UTF_8));
                }
                verified.add(artifact);
            }
            if (sources.values().stream().noneMatch(value -> value != null && !value.isBlank())
                    || manifest.tests().stream().noneMatch(test -> "FRONTEND_API".equals(test.kind()))
                    || manifest.tests().stream().noneMatch(test -> "FRONTEND_COMPONENT".equals(test.kind()))) {
                throw new IOException("frontend API and component tests are required");
            }
            return new TestInputs(Map.copyOf(sources), List.copyOf(verified));
        } catch (Exception error) {
            throw rejected("E3B-S3 requires unchanged E3A frontend API/component tests and their manifest.",
                    "FrontendTestsInvalid");
        }
    }

    private void verifyBackendComplete(Path root, String planHash, String contractHash) {
        Path manifestPath = resolve(root, BACKEND_MANIFEST);
        try {
            rejectSymlinkPath(root, manifestPath);
            JsonNode manifest = json.readTree(manifestPath.toFile());
            if (!"1.0".equals(manifest.path("schemaVersion").asText())
                    || !planHash.equals(manifest.path("planSha256").asText())
                    || !contractHash.equals(manifest.path("contractSha256").asText())
                    || !manifest.path("lastBuild").path("passed").asBoolean()
                    || !manifest.path("files").isArray() || manifest.path("files").isEmpty()) {
                throw new IOException("E3B-S2 backend result is missing, failed, or belongs to different inputs");
            }
            for (JsonNode artifact : manifest.path("files")) {
                String relative = artifact.path("path").asText();
                String expectedHash = artifact.path("sha256").asText();
                if (!relative.startsWith("backend/src/main/java/generated/app/")
                        && !dev.softwarefactory.backend.BackendSourceValidator.isMigrationPath(relative)) {
                    throw new IOException("backend manifest contains a path outside its boundary");
                }
                if (!safeRelativePath(relative) || !SHA256.matcher(expectedHash).matches()) {
                    throw new IOException("backend manifest contains an invalid source record");
                }
                Path source = resolve(root, relative);
                rejectSymlinkPath(root, source);
                if (!Files.isRegularFile(source) || !sha256(Files.readAllBytes(source)).equalsIgnoreCase(expectedHash)) {
                    throw new IOException("backend source does not match its manifest hash");
                }
            }
        } catch (Exception error) {
            throw rejected("Frontend generation requires a successful, unchanged E3B-S2 backend for the same plan and contract.",
                    "FrontendBackendPrerequisiteInvalid");
        }
    }

    private FrontendState readFrontendState(Path root, String planHash, String contractHash) {
        Path manifestPath = resolve(root, FRONTEND_MANIFEST);
        if (!Files.exists(manifestPath)) return new FrontendState(Map.of(), null);
        try {
            rejectSymlinkPath(root, manifestPath);
            PersistedFrontendManifest manifest = json.readerFor(PersistedFrontendManifest.class)
                    .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(manifestPath.toFile());
            if (!"1.0".equals(manifest.schemaVersion()) || !planHash.equals(manifest.planSha256())
                    || !contractHash.equals(manifest.contractSha256()) || manifest.files() == null) {
                throw new IOException("manifest inputs differ");
            }
            Map<String, String> files = new LinkedHashMap<>();
            for (SourceArtifact artifact : manifest.files()) {
                if (artifact == null || !safeFrontendPath(artifact.path())
                        || !SHA256.matcher(artifact.sha256() == null ? "" : artifact.sha256()).matches()) {
                    throw new IOException("invalid generated frontend source record");
                }
                Path source = resolve(root, artifact.path());
                rejectSymlinkPath(root, source);
                byte[] contents = Files.readAllBytes(source);
                if (!sha256(contents).equalsIgnoreCase(artifact.sha256())) throw new IOException("generated source changed");
                files.put(artifact.path(), new String(contents, StandardCharsets.UTF_8));
            }
            return new FrontendState(Map.copyOf(files), manifest);
        } catch (Exception error) {
            throw rejected("Existing generated frontend files or their manifest changed; refusing an unsafe repair.",
                    "FrontendManifestInvalid");
        }
    }

    private Map<String, String> withFactoryOwnedFiles(Map<String, String> files, Map<String, String> factoryFiles) {
        var result = new LinkedHashMap<String, String>(files);
        for (Map.Entry<String, String> factoryFile : factoryFiles.entrySet()) {
            String previous = result.put(factoryFile.getKey(), factoryFile.getValue());
            if (previous != null && !previous.equals(factoryFile.getValue())) {
                throw rejected("A saved factory-owned frontend file differs from its current plan or API contract.",
                        "FrontendFactoryFileMismatch");
            }
        }
        return Map.copyOf(result);
    }

    private Map<String, String> withoutFactoryFiles(Map<String, String> files, Set<String> factoryPaths) {
        var result = new LinkedHashMap<String, String>(files);
        factoryPaths.forEach(result::remove);
        return Map.copyOf(result);
    }

    private FrontendGeneration withoutEchoedTestsAndFactoryFiles(FrontendGeneration generation) {
        List<FrontendGeneration.GeneratedFile> productionFiles = generation.files().stream()
                .filter(file -> file != null && !sourceValidator.isTestPath(file.path())
                        && !FrontendSourceValidator.FACTORY_OWNED_PATHS.contains(file.path())).toList();
        return new FrontendGeneration(generation.schemaVersion(), productionFiles);
    }

    private FrontendGeneration ensureRequiredAppShell(FrontendGeneration generation) {
        List<FrontendGeneration.GeneratedFile> files = new ArrayList<>(generation.files());
        String appPath = "frontend/src/App.jsx";
        FrontendGeneration.GeneratedFile app = files.stream().filter(file -> appPath.equals(file.path())).findFirst().orElse(null);
        String appSource = app == null || app.contents() == null ? "" : app.contents().toLowerCase(java.util.Locale.ROOT);
        boolean rendersPages = appSource.contains("app_config.pages.map");
        boolean composesCrudWorkspace = appSource.contains("<crudworkspace");
        boolean rendersPageNamesAsHeadings = Pattern.compile("(?s)<h[2-6][^>]*>\\s*\\{\\s*page\\.name\\s*}\\s*</h[2-6]>")
                .matcher(appSource).find();
        if (rendersPages && composesCrudWorkspace && rendersPageNamesAsHeadings
                && appSource.contains("<main") && appSource.contains("<h1")) return generation;
        files.removeIf(file -> appPath.equals(file.path()));
        files.add(new FrontendGeneration.GeneratedFile(appPath, FALLBACK_APP_SHELL));
        return new FrontendGeneration(generation.schemaVersion(), List.copyOf(files));
    }

    private FrontendGeneration ensureImportedStylesheets(FrontendGeneration generation, Map<String, String> existingFiles,
            Path root) {
        List<FrontendGeneration.GeneratedFile> files = new ArrayList<>(generation.files());
        Set<String> available = new LinkedHashSet<>(existingFiles.keySet());
        files.forEach(file -> available.add(file.path()));
        List<FrontendGeneration.GeneratedFile> missingStylesheets = new ArrayList<>();
        for (FrontendGeneration.GeneratedFile source : files) {
            if (!source.path().matches(".*\\.(js|jsx|ts|tsx)$")) continue;
            Matcher imports = CSS_IMPORT.matcher(source.contents());
            while (imports.find()) {
                String specifier = imports.group(1);
                if (!specifier.startsWith(".")) continue;
                Path parent = Path.of(source.path()).getParent();
                if (parent == null) continue;
                String relative = parent.resolve(specifier).normalize().toString().replace('\\', '/');
                if (!relative.startsWith("frontend/src/") || available.contains(relative)) continue;
                Path target = root.resolve(relative).normalize();
                if (target.startsWith(root) && Files.isRegularFile(target) && !Files.isSymbolicLink(target)) continue;
                available.add(relative);
                missingStylesheets.add(new FrontendGeneration.GeneratedFile(relative, DEFAULT_APP_SHELL_CSS));
            }
        }
        files.addAll(missingStylesheets);
        return new FrontendGeneration(generation.schemaVersion(), List.copyOf(files));
    }

    private FrontendGeneration readOrGenerate(Path root, int attempt, int repairNumber, ImplementationPlan plan,
            JsonNode contract, Map<String, String> tests, Map<String, String> existing, StageResult repairContext) {
        Path cache = resolve(root, RESPONSE_DIR + "/response-a" + attempt + "-r" + repairNumber + ".json");
        if (Files.exists(cache)) {
            try {
                rejectSymlinkPath(root, cache);
                FrontendGeneration generation = json.readerFor(FrontendGeneration.class)
                        .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(cache.toFile());
                if (generation == null || !"1.0".equals(generation.schemaVersion())) throw new IOException("unsupported cached response schema");
                return generation;
            } catch (Exception error) {
                throw rejected("Cached frontend agent response is invalid; refusing to repeat a potentially different generation.",
                        "FrontendResponseCacheInvalid");
            }
        }
        FrontendGeneration generation;
        try {
            generation = agent.generate(plan, contract, tests, existing, repairContext);
        } catch (FrontendAgentException error) {
            if (error.retryable()) throw ApplicationFailure.newFailure(error.getMessage(), "FrontendProviderFailure");
            throw rejected(error.getMessage(), "FrontendAgentInvalid");
        }
        try {
            writeJsonNew(cache, generation);
        } catch (IOException error) {
            throw ApplicationFailure.newFailure("Frontend agent response could not be cached for a safe activity retry.",
                    "FrontendResponseCacheWriteFailure");
        }
        return generation;
    }

    private void preflightWrites(Path root, Map<String, String> files, Map<String, String> trackedFiles) throws IOException {
        for (Map.Entry<String, String> file : files.entrySet()) {
            Path target = resolve(root, file.getKey());
            rejectSymlinkPath(root, target);
            Path parent = target.getParent();
            while (parent != null && parent.startsWith(root)) {
                if (Files.exists(parent) && !Files.isDirectory(parent)) {
                    throw new IllegalArgumentException("A non-directory blocks frontend source path " + file.getKey() + ".");
                }
                if (parent.equals(root)) break;
                parent = parent.getParent();
            }
            if (Files.exists(target)) {
                if (!Files.isRegularFile(target)) throw new IllegalArgumentException("Refusing to overwrite non-file " + file.getKey() + ".");
                String previous = trackedFiles.get(file.getKey());
                String existing = Files.readString(target);
                boolean knownTemplatePlaceholder = previous == null && file.getKey().equals("frontend/src/App.jsx")
                        && existing.equals(TEMPLATE_APP);
                if (previous == null && !knownTemplatePlaceholder && !existing.equals(file.getValue())) {
                    throw new IllegalArgumentException("Refusing to overwrite untracked frontend source " + file.getKey() + ".");
                }
                if (previous != null && !previous.equals(existing)) {
                    throw new IllegalArgumentException("Tracked frontend source changed outside the stage: " + file.getKey() + ".");
                }
            }
        }
    }

    private void writeSources(Path root, Map<String, String> files) throws IOException {
        for (Map.Entry<String, String> file : files.entrySet()) writeAtomic(resolve(root, file.getKey()), file.getValue());
    }

    private void verifyTestsUnchanged(Path root, List<Artifact> artifacts) {
        try {
            for (Artifact artifact : artifacts) {
                Path path = resolve(root, artifact.path());
                rejectSymlinkPath(root, path);
                if (!sha256(Files.readAllBytes(path)).equalsIgnoreCase(artifact.sha256())) {
                    throw new IOException("authored test changed");
                }
            }
        } catch (IOException error) {
            throw rejected("Frontend agent changed an E3A-authored test file; the stage stopped.", "FrontendChangedAuthoredTests");
        }
    }

    private FrontendState saveState(Path root, Map<String, String> files, String planHash, String contractHash,
            FrontendBuildResult build) {
        List<SourceArtifact> artifacts = files.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(entry -> new SourceArtifact(entry.getKey(), sha256(entry.getValue().getBytes(StandardCharsets.UTF_8))))
                .toList();
        PersistedFrontendManifest manifest = new PersistedFrontendManifest("1.0", planHash, contractHash, artifacts,
                new BuildRecord(build.passed(), build.exitCode(), build.durationMillis(), build.command(), build.timedOut(),
                        Instant.now().toString()));
        try {
            writeJsonReplace(resolve(root, FRONTEND_MANIFEST), manifest);
            return new FrontendState(Map.copyOf(files), manifest);
        } catch (IOException error) {
            throw ApplicationFailure.newFailure("Frontend source and build manifest could not be saved.", "FrontendManifestWriteFailure");
        }
    }

    private void writeJsonNew(Path target, Object value) throws IOException {
        byte[] contents = json.writerWithDefaultPrettyPrinter().writeValueAsBytes(value);
        if (Files.exists(target)) {
            if (!java.util.Arrays.equals(Files.readAllBytes(target), contents)) throw new IOException("cache collision");
            return;
        }
        writeAtomic(target, contents);
    }

    private void writeJsonReplace(Path target, Object value) throws IOException {
        writeAtomic(target, json.writerWithDefaultPrettyPrinter().writeValueAsBytes(value));
    }

    private void writeAtomic(Path target, byte[] contents) throws IOException {
        Files.createDirectories(target.getParent());
        Path temporary = Files.createTempFile(target.getParent(), ".frontend-", ".tmp");
        try {
            Files.write(temporary, contents);
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private void writeAtomic(Path target, String contents) throws IOException {
        writeAtomic(target, contents.getBytes(StandardCharsets.UTF_8));
    }

    private Path resolve(Path root, String relative) {
        Path path = root.resolve(relative).normalize();
        if (!path.startsWith(root) || path.equals(root)) {
            throw rejected("Frontend artifact path escapes the assigned run workspace.", "FrontendPathRejected");
        }
        return path;
    }

    private void rejectSymlinkPath(Path root, Path target) throws IOException {
        if (!target.startsWith(root)) throw new IOException("path outside workspace");
        Path cursor = root;
        for (Path part : root.relativize(target)) {
            cursor = cursor.resolve(part);
            if (Files.isSymbolicLink(cursor)) throw new IOException("symlink in workspace path");
        }
    }

    private boolean safeFrontendPath(String path) {
        return path != null && (path.equals(FrontendSourceValidator.API_CLIENT)
                || path.startsWith("frontend/src/") && !path.equals("frontend/src/main.jsx")
                && !path.contains("/test/") && !path.matches(".*\\.(test|spec)\\.(js|jsx|ts|tsx)$"))
                && safeRelativePath(path);
    }

    private boolean safeRelativePath(String path) {
        if (path == null || path.isBlank() || path.startsWith("/") || path.contains("\\") || path.contains(":")
                || path.contains("\u0000")) return false;
        for (String segment : path.split("/", -1)) if (segment.isBlank() || segment.equals(".") || segment.equals("..")) return false;
        return true;
    }

    private String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (Exception error) {
            throw new IllegalStateException("SHA-256 is required by the Java runtime.", error);
        }
    }

    private String safeDetail(String value) {
        if (value == null || value.isBlank()) return "No additional detail is available.";
        String clean = value.replaceAll("(?i)(api[_ -]?key|token|password)\\s*[:=]\\s*[^ ,;]+", "$1=[redacted]");
        return clean.substring(0, Math.min(clean.length(), 1_000));
    }

    private ApplicationFailure rejected(String message, String type) {
        return ApplicationFailure.newNonRetryableFailure(message, type);
    }

    record SourceArtifact(String path, String sha256) {}
    record BuildRecord(boolean passed, int exitCode, long durationMillis, String command, boolean timedOut, String completedAt) {}
    record PersistedFrontendManifest(String schemaVersion, String planSha256, String contractSha256,
            List<SourceArtifact> files, BuildRecord lastBuild) {}
    private record PlanFile(ImplementationPlan plan, String hash) {}
    private record TestInputs(Map<String, String> sources, List<Artifact> artifacts) {}
    private record FrontendState(Map<String, String> files, PersistedFrontendManifest manifest) {}
}
