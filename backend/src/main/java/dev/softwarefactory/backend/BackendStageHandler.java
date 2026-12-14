package dev.softwarefactory.backend;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Executes E3B-S2 inside the run workspace and leaves a verifiable source/build manifest. */
@Component
public class BackendStageHandler implements GenerationStageHandler {
    static final String PLAN = ".factory/plan.json";
    static final String TEST_MANIFEST = ".factory/test-manifest.json";
    static final String CONTRACT = ".factory/api-contract.json";
    static final String BACKEND_MANIFEST = ".factory/backend-manifest.json";
    static final String RESPONSE_DIR = ".factory/backend-agent-responses";
    private static final String WORKSPACE = ".factory/workspace.json";
    private static final Pattern SHA256 = Pattern.compile("[a-fA-F0-9]{64}");
    private static final Set<String> BACKEND_TEST_KINDS = Set.of("BACKEND_UNIT", "BACKEND_INTEGRATION");

    private final ObjectMapper json;
    private final BackendAgent agent;
    private final BackendApiContractWriter contracts;
    private final BackendMigrationWriter migrations;
    private final BackendRepositoryWriter repositories;
    private final BackendCatalogSeedData catalogs;
    private final BackendExceptionHandlerWriter exceptionHandlers;
    private final BackendCrudSourceWriter crudSources = new BackendCrudSourceWriter();
    private final BackendControllerWriter controllers = new BackendControllerWriter();
    private final BackendSourceNormalizer sourceNormalizer = new BackendSourceNormalizer();
    private final BackendSourceValidator sourceValidator;
    private final BackendBuildRunner builds;
    private final int maxBuildRepairs;

    public BackendStageHandler(ObjectMapper json, BackendAgent agent, BackendApiContractWriter contracts,
            BackendMigrationWriter migrations, BackendRepositoryWriter repositories, BackendCatalogSeedData catalogs,
            BackendSourceValidator sourceValidator,
            BackendExceptionHandlerWriter exceptionHandlers, BackendBuildRunner builds,
            @Value("${factory.backend.max-build-repairs:1}") int maxBuildRepairs) {
        this.json = json;
        this.agent = agent;
        this.contracts = contracts;
        this.migrations = migrations;
        this.repositories = repositories;
        this.catalogs = catalogs;
        this.exceptionHandlers = exceptionHandlers;
        this.sourceValidator = sourceValidator;
        this.builds = builds;
        this.maxBuildRepairs = Math.max(0, Math.min(2, maxBuildRepairs));
    }

    @Override
    public Stage stage() {
        return Stage.BACKEND;
    }

    @Override
    public StageResult execute(UUID runId, Path workspace, int attempt, StageResult repairContext) {
        Path root = safeWorkspace(workspace);
        verifyWorkspaceMetadata(root, runId);
        PlanFile planFile = readPlan(root);
        ImplementationPlan plan = planFile.plan();
        if (plan.blockers() != null && !plan.blockers().isEmpty()) {
            throw rejected("Backend generation cannot start while the validated plan has blocking items.", "BackendPlanBlocked");
        }
        TestInputs tests = readBackendTests(root);
        byte[] contractBytes;
        JsonNode contractNode;
        try {
            Path contractPath = resolve(root, CONTRACT);
            rejectSymlinkPath(root, contractPath);
            contractBytes = Files.readAllBytes(contractPath);
            contractNode = json.readTree(contractBytes);
            if (!contracts.create(plan).equals(contractNode)) throw new IOException("contract differs from validated plan");
        } catch (Exception error) {
            throw rejected("Backend generation requires E2B's shared OpenAPI contract matching the validated plan.",
                    "BackendContractInvalid");
        }
        String contractHash = sha256(contractBytes);

        BackendState state = readBackendState(root, planFile.hash(), contractHash);
        Map<String, String> agentInput = withFactoryOwnedFiles(state.files(), plan);
        int repairNumber = 0;
        StageResult context = repairContext;
        BackendBuildResult build;
        do {
            BackendGeneration generation = readOrGenerate(root, attempt, repairNumber, plan, contractNode,
                    tests.sources(), agentInput, context);
            Map<String, String> merged = agentInput;
            List<String> changedPaths;
            try {
                List<BackendGeneration.GeneratedFile> normalizedFiles = generation.files().stream()
                        .filter(file -> !isAuthoredTestEcho(file, tests.sources()))
                        .map(file -> sourceNormalizer.normalize(file, plan))
                        .toList();
                if (!normalizedFiles.isEmpty()) {
                    sourceValidator.validateDelta(normalizedFiles);
                    List<BackendGeneration.GeneratedFile> agentOwned = normalizedFiles.stream()
                            .filter(file -> plan.entities().stream().noneMatch(entity -> file.path().equals(repositoryPath(entity.name())))
                                    && plan.entities().stream().noneMatch(entity -> file.path().equals(controllerPath(entity.name())))
                                    && !crudSources.ownsPath(plan, file.path())
                                    && !file.path().equals("backend/src/main/java/generated/app/ApiExceptionHandler.java"))
                            .toList();
                    merged = sourceValidator.merge(agentInput, agentOwned);
                } else {
                    // A repair model may echo only a protected test file. Once the source already exists,
                    // retain that implementation and rerun the build against the factory-authored tests.
                    merged = agentInput;
                }
                sourceValidator.validateComplete(plan, merged);
                Map<String, String> previousFiles = state.files();
                changedPaths = merged.entrySet().stream()
                        .filter(entry -> !java.util.Objects.equals(previousFiles.get(entry.getKey()), entry.getValue()))
                        .map(Map.Entry::getKey).sorted().toList();
            } catch (IllegalArgumentException error) {
                if (repairNumber < maxBuildRepairs) {
                    repairNumber++;
                    agentInput = merged;
                    context = new StageResult(false, "Backend source validation failed: " + safeDetail(error.getMessage()),
                            "BACKEND", "Generated backend source must satisfy the validated plan and API contract.");
                    continue;
                }
                throw rejected("Backend agent output failed source or path validation: " + safeDetail(error.getMessage()),
                        "BackendOutputRejected");
            }
            try {
                preflightWrites(root, merged.entrySet().stream()
                        .map(entry -> new BackendGeneration.GeneratedFile(entry.getKey(), entry.getValue())).toList(), state.files());
                writeSources(root, merged);
            } catch (IllegalArgumentException error) {
                throw rejected("Backend agent output failed source-path validation: " + safeDetail(error.getMessage()),
                        "BackendOutputRejected");
            } catch (IOException error) {
                throw ApplicationFailure.newFailure("Validated backend source files could not be written to the run workspace.",
                        "BackendWriteFailure");
            }
            verifyTestsUnchanged(root, tests.artifacts());
            state = new BackendState(merged, state.manifest());
            build = builds.run(root);
            state = saveState(root, state.files(), planFile.hash(), contractHash, build);
            if (build.passed()) {
                return new StageResult(true, "Generated " + state.files().size() + " backend source files; this pass changed: "
                        + String.join(", ", changedPaths) + ". Shared contract: " + CONTRACT + ". " + build.command() + " passed in "
                        + build.durationMillis() + " ms. Build log: .factory/backend-build.log; source hashes: "
                        + BACKEND_MANIFEST + ".", null, null);
            }
            if (repairNumber >= maxBuildRepairs) break;
            repairNumber++;
            agentInput = state.files();
            context = new StageResult(false, build.details(), "BACKEND", "Generated backend Maven tests must pass.");
        } while (true);

        return new StageResult(false, "Backend source was generated, but " + build.command() + " failed with exit code "
                + build.exitCode() + (build.timedOut() ? " after timeout" : "")
                + ". The bounded build log is .factory/backend-build.log. Last generated paths and hashes are recorded in "
                + BACKEND_MANIFEST + ". Details: " + safeDetail(build.details()), "BACKEND",
                "Generated backend Maven tests must pass.");
    }

    private boolean isAuthoredTestEcho(BackendGeneration.GeneratedFile file, Map<String, String> tests) {
        if (file == null || file.path() == null || !file.path().startsWith("backend/src/test/java/")) return false;
        if (tests.containsKey(file.path())) return true;
        throw new IllegalArgumentException("Backend agent attempted to change authored test file " + file.path() + ".");
    }

    private Path safeWorkspace(Path workspace) {
        try {
            if (Files.isSymbolicLink(workspace)) throw new IOException("workspace symlink");
            Path root = workspace.toRealPath();
            if (!Files.isDirectory(root)) throw new IOException("workspace directory missing");
            return root;
        } catch (IOException error) {
            throw rejected("Backend run workspace is missing or unsafe.", "BackendWorkspaceMissing");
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
            throw rejected("Backend generation requires valid E3B-S1 workspace metadata for this run.", "BackendWorkspaceMetadataInvalid");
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
                    || plan.entities().isEmpty() || plan.apiOperations() == null || plan.apiOperations().isEmpty()) {
                throw new IOException("plan schema or required data missing");
            }
            return new PlanFile(plan, sha256(contents));
        } catch (Exception error) {
            throw rejected("Backend generation requires a valid E2B .factory/plan.json artifact.", "BackendPlanInvalid");
        }
    }

    private TestInputs readBackendTests(Path root) {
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
                if (BACKEND_TEST_KINDS.contains(artifact.kind())) {
                    if (!artifact.path().startsWith("backend/src/test/java/") || !artifact.path().endsWith("Test.java")) {
                        throw new IOException("backend test path does not match its kind");
                    }
                    sources.put(artifact.path(), new String(contents, StandardCharsets.UTF_8));
                }
                verified.add(artifact);
            }
            if (sources.isEmpty()) throw new IOException("no backend tests authored");
            return new TestInputs(Map.copyOf(sources), List.copyOf(verified));
        } catch (Exception error) {
            throw rejected("E3B-S2 requires unchanged E3A backend unit/integration tests and their manifest.", "BackendTestsInvalid");
        }
    }

    private BackendState readBackendState(Path root, String planHash, String contractHash) {
        Path manifestPath = resolve(root, BACKEND_MANIFEST);
        if (!Files.exists(manifestPath)) return new BackendState(Map.of(), null);
        try {
            rejectSymlinkPath(root, manifestPath);
            PersistedBackendManifest manifest = json.readerFor(PersistedBackendManifest.class)
                    .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(manifestPath.toFile());
            if (!"1.0".equals(manifest.schemaVersion()) || !planHash.equals(manifest.planSha256())
                    || !contractHash.equals(manifest.contractSha256()) || manifest.files() == null) {
                throw new IOException("manifest inputs differ");
            }
            Map<String, String> files = new LinkedHashMap<>();
            for (SourceArtifact artifact : manifest.files()) {
                if (artifact == null || !safeBackendPath(artifact.path())
                        || !SHA256.matcher(artifact.sha256() == null ? "" : artifact.sha256()).matches()) {
                    throw new IOException("invalid generated source record");
                }
                Path source = resolve(root, artifact.path());
                rejectSymlinkPath(root, source);
                byte[] contents = Files.readAllBytes(source);
                if (!sha256(contents).equalsIgnoreCase(artifact.sha256())) throw new IOException("generated source changed");
                files.put(artifact.path(), new String(contents, StandardCharsets.UTF_8));
            }
            return new BackendState(Map.copyOf(files), manifest);
        } catch (Exception error) {
            throw rejected("Existing generated backend files or their manifest changed; refusing an unsafe repair.",
                    "BackendManifestInvalid");
        }
    }

    private Map<String, String> withFactoryOwnedFiles(Map<String, String> files, ImplementationPlan plan) {
        String expected = migrations.create(plan);
        var result = new LinkedHashMap<String, String>(files);
        List<String> existingMigrations = result.keySet().stream().filter(BackendSourceValidator::isMigrationPath).toList();
        if (existingMigrations.isEmpty()) {
            result.put(BackendSourceValidator.MIGRATION, expected);
        } else if (existingMigrations.size() != 1 || !expected.equals(result.get(existingMigrations.getFirst()))) {
            throw rejected("The saved Flyway migration does not match the validated plan.", "BackendMigrationMismatch");
        }
        for (var entity : plan.entities()) {
            String path = repositoryPath(entity.name());
            String repository = repositories.create(entity, supportedFigureNames(plan), catalogs.forEntity(plan, entity));
            if (result.containsKey(path) && !repository.equals(result.get(path))) {
                throw rejected("The saved repository source does not match the plan-derived persistence contract.",
                        "BackendRepositoryMismatch");
            }
            result.put(path, repository);
            result.put(controllerPath(entity.name()), controllers.create(plan, entity));
        }
        for (var entry : crudSources.create(plan).entrySet()) {
            if (result.containsKey(entry.getKey()) && !entry.getValue().equals(result.get(entry.getKey()))) {
                throw rejected("The saved entity or request DTO differs from the plan-derived data contract.",
                        "BackendModelMismatch");
            }
            result.put(entry.getKey(), entry.getValue());
        }
        String exceptionHandlerPath = "backend/src/main/java/generated/app/ApiExceptionHandler.java";
        String exceptionHandler = exceptionHandlers.create();
        if (result.containsKey(exceptionHandlerPath) && !exceptionHandler.equals(result.get(exceptionHandlerPath))) {
            throw rejected("The saved API error handler differs from the factory validation/error response contract.",
                    "BackendExceptionHandlerMismatch");
        }
        result.put(exceptionHandlerPath, exceptionHandler);
        return Map.copyOf(result);
    }

    private List<String> supportedFigureNames(ImplementationPlan plan) {
        String scope = plan.appName() + " " + plan.purpose() + " "
                + plan.pages().stream().map(page -> page.name() + " " + page.description())
                        .collect(java.util.stream.Collectors.joining(" ")) + " "
                + plan.acceptanceCriteria().stream().map(ImplementationPlan.AcceptanceCriterion::description)
                        .collect(java.util.stream.Collectors.joining(" ")) + " "
                + plan.apiOperations().stream().map(ImplementationPlan.ApiOperation::description)
                        .collect(java.util.stream.Collectors.joining(" "));
        boolean selector = java.util.regex.Pattern.compile("(?i)\\b(select|selection|selector|choose|choice|pick)\\b")
                .matcher(scope).find();
        boolean animated = java.util.regex.Pattern.compile("(?i)\\b(three\\.?js|3d|walk|walking|roam|roaming|wander|wandering|animation)\\b")
                .matcher(scope).find();
        if (!selector || !animated) return List.of();
        return List.of("Horse", "Dog", "Cat").stream()
                .filter(name -> java.util.regex.Pattern.compile("(?i)\\b" + name + "\\b").matcher(scope).find())
                .toList();
    }

    private String repositoryPath(String entityName) {
        String className = BackendNames.className(entityName);
        return "backend/src/main/java/generated/app/" + BackendNames.packageName(entityName) + "/" + className + "Repository.java";
    }

    private String controllerPath(String entityName) {
        String className = BackendNames.className(entityName);
        return "backend/src/main/java/generated/app/" + BackendNames.packageName(entityName) + "/" + className + "Controller.java";
    }

    private BackendGeneration readOrGenerate(Path root, int attempt, int repairNumber, ImplementationPlan plan,
            JsonNode contract, Map<String, String> tests, Map<String, String> existing, StageResult repairContext) {
        Path cache = resolve(root, RESPONSE_DIR + "/response-a" + attempt + "-r" + repairNumber + ".json");
        if (Files.exists(cache)) {
            try {
                rejectSymlinkPath(root, cache);
                BackendGeneration generation = json.readerFor(BackendGeneration.class)
                        .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(cache.toFile());
                if (generation == null || !"1.0".equals(generation.schemaVersion())) throw new IOException("unsupported cached response schema");
                return generation;
            } catch (Exception error) {
                throw rejected("Cached backend agent response is invalid; refusing to repeat a potentially different generation.",
                        "BackendResponseCacheInvalid");
            }
        }
        BackendGeneration generation;
        try {
            generation = agent.generate(plan, contract, tests, existing, repairContext);
        } catch (BackendAgentException error) {
            if (error.retryable()) throw ApplicationFailure.newFailure(error.getMessage(), "BackendProviderFailure");
            throw rejected(error.getMessage(), "BackendAgentInvalid");
        }
        try {
            writeJsonNew(cache, generation);
        } catch (IOException error) {
            throw ApplicationFailure.newFailure("Backend agent response could not be cached for a safe activity retry.",
                    "BackendResponseCacheWriteFailure");
        }
        return generation;
    }

    private void preflightWrites(Path root, List<BackendGeneration.GeneratedFile> files, Map<String, String> trackedFiles) throws IOException {
        for (BackendGeneration.GeneratedFile file : files) {
            Path target = resolve(root, file.path());
            rejectSymlinkPath(root, target);
            Path parent = target.getParent();
            while (parent != null && parent.startsWith(root)) {
                if (Files.exists(parent) && !Files.isDirectory(parent)) {
                    throw new IllegalArgumentException("A non-directory blocks backend source path " + file.path() + ".");
                }
                if (parent.equals(root)) break;
                parent = parent.getParent();
            }
            if (Files.exists(target)) {
                String previous = trackedFiles.get(file.path());
                if (!Files.isRegularFile(target) || previous == null && !Files.readString(target).equals(file.contents())) {
                    throw new IllegalArgumentException("Refusing to overwrite untracked backend source " + file.path() + ".");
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
            throw rejected("Backend agent changed an E3A-authored test file; the stage stopped.", "BackendChangedAuthoredTests");
        }
    }

    private BackendState saveState(Path root, Map<String, String> files, String planHash, String contractHash,
            BackendBuildResult build) {
        List<SourceArtifact> artifacts = files.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> new SourceArtifact(entry.getKey(), sha256(entry.getValue().getBytes(StandardCharsets.UTF_8))))
                .toList();
        PersistedBackendManifest manifest = new PersistedBackendManifest("1.0", planHash, contractHash, artifacts,
                new BuildRecord(build.passed(), build.exitCode(), build.durationMillis(), build.command(), build.timedOut(),
                        Instant.now().toString()));
        try {
            writeJsonReplace(resolve(root, BACKEND_MANIFEST), manifest);
            return new BackendState(Map.copyOf(files), manifest);
        } catch (IOException error) {
            throw ApplicationFailure.newFailure("Backend source and build manifest could not be saved.", "BackendManifestWriteFailure");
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
        byte[] contents = json.writerWithDefaultPrettyPrinter().writeValueAsBytes(value);
        writeAtomic(target, contents);
    }

    private void writeAtomic(Path target, byte[] contents) throws IOException {
        Files.createDirectories(target.getParent());
        Path temporary = Files.createTempFile(target.getParent(), ".backend-", ".tmp");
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
            throw rejected("Backend artifact path escapes the assigned run workspace.", "BackendPathRejected");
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

    private boolean safeBackendPath(String path) {
        return path != null && (path.startsWith("backend/src/main/java/generated/app/")
                || BackendSourceValidator.isMigrationPath(path)) && safeRelativePath(path);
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
    record PersistedBackendManifest(String schemaVersion, String planSha256, String contractSha256,
            List<SourceArtifact> files, BuildRecord lastBuild) {}
    private record PlanFile(ImplementationPlan plan, String hash) {}
    private record TestInputs(Map<String, String> sources, List<Artifact> artifacts) {}
    private record BackendState(Map<String, String> files, PersistedBackendManifest manifest) {}
}
