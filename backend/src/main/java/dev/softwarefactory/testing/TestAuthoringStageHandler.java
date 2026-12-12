package dev.softwarefactory.testing;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.planning.ImplementationPlan;
import dev.softwarefactory.runs.GenerationStageHandler;
import dev.softwarefactory.runs.RunContracts.Stage;
import dev.softwarefactory.runs.RunContracts.StageResult;
import dev.softwarefactory.testing.TestAuthoringManifest.Artifact;
import dev.softwarefactory.testing.TestAuthoringManifest.AuthoredTest;
import dev.softwarefactory.testing.TestAuthoringManifest.Persisted;
import io.temporal.failure.ApplicationFailure;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class TestAuthoringStageHandler implements GenerationStageHandler {
    private static final String RESPONSE_CACHE = ".factory/test-authoring-response.json";
    private static final String MANIFEST = ".factory/test-manifest.json";
    private static final String API_CONTRACT = ".factory/api-contract.json";

    private final ObjectMapper json;
    private final TestAuthoringAgent agent;

    public TestAuthoringStageHandler(ObjectMapper json, TestAuthoringAgent agent) {
        this.json = json;
        this.agent = agent;
    }

    @Override
    public Stage stage() {
        return Stage.TEST_AUTHORING;
    }

    @Override
    public StageResult execute(java.util.UUID runId, Path workspace, int attempt, StageResult repairContext) {
        Path root = safeWorkspace(workspace);
        ImplementationPlan plan = readPlan(root);
        JsonNode apiContract = readApiContract(root);
        try {
            agent.validateApiContract(plan, apiContract);
        } catch (TestAuthoringException error) {
            throw ApplicationFailure.newNonRetryableFailure(error.getMessage(), "ApiContractInvalid");
        }
        TestAuthoringManifest manifest = readCachedResponse(root);
        if (manifest == null) {
            try {
                manifest = agent.author(plan, apiContract);
            } catch (TestAuthoringException error) {
                if (error.retryable()) throw ApplicationFailure.newFailure(error.getMessage(), "TestAuthoringProviderFailure");
                throw ApplicationFailure.newNonRetryableFailure(error.getMessage(), "InvalidTestSuite");
            }
            writeJson(root.resolve(RESPONSE_CACHE), manifest, "Test authoring response could not be cached.");
        }
        validateAgainstPlan(plan, manifest);
        List<Artifact> artifacts = manifest.tests().stream().map(test -> new Artifact(test.path(), test.kind(), test.criterionIds(),
                test.expectedInitialStatus(), sha256(test.contents()))).toList();
        int automated = (int) manifest.criteria().stream().filter(c -> "AUTOMATED".equals(c.disposition())).count();
        int manual = manifest.criteria().size() - automated;
        Persisted report = new Persisted("1.0", plan.schemaVersion(), manifest.criteria(), artifacts, automated, manual);
        preflight(root, manifest.tests(), report);
        writeTestFiles(root, manifest.tests());
        writeJson(root.resolve(MANIFEST), report, "Test authoring manifest could not be saved.");
        String paths = artifacts.stream().limit(8).map(Artifact::path).collect(java.util.stream.Collectors.joining(", "));
        if (artifacts.size() > 8) paths += ", … (see manifest for all paths)";
        return new StageResult(true, "Authored " + artifacts.size() + " test files covering " + automated
                + " automated and " + manual + " manual criteria. Files: " + paths + ". Manifest: " + MANIFEST
                + ". The expected initial RED status is recorded before E3B implementation; no tests were executed.", null, null);
    }

    private Path safeWorkspace(Path workspace) {
        try {
            Path root = workspace.toRealPath();
            if (!Files.isDirectory(root)) throw new IOException("not a directory");
            return root;
        } catch (IOException error) {
            throw ApplicationFailure.newNonRetryableFailure("Test authoring run workspace is missing or unreadable.", "TestWorkspaceMissing");
        }
    }

    private ImplementationPlan readPlan(Path root) {
        Path metadata = root.resolve(".factory");
        if (Files.isSymbolicLink(metadata) || !Files.isDirectory(metadata)) {
            throw ApplicationFailure.newNonRetryableFailure("E2B plan metadata directory is missing or unsafe.", "ValidatedPlanMissing");
        }
        Path file = root.resolve(".factory/plan.json");
        if (!Files.isRegularFile(file) || Files.isSymbolicLink(file)) {
            throw ApplicationFailure.newNonRetryableFailure("Test authoring requires the validated .factory/plan.json artifact from E2B.",
                    "ValidatedPlanMissing");
        }
        try {
            return json.readerFor(ImplementationPlan.class).with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                    .readValue(file.toFile());
        } catch (Exception error) {
            throw ApplicationFailure.newNonRetryableFailure("The E2B plan artifact could not be read as schema version 1.0.",
                    "ValidatedPlanInvalid");
        }
    }

    private TestAuthoringManifest readCachedResponse(Path root) {
        Path cache = root.resolve(RESPONSE_CACHE);
        if (!Files.exists(cache)) return null;
        if (Files.isSymbolicLink(cache) || !Files.isRegularFile(cache)) {
            throw ApplicationFailure.newNonRetryableFailure("Cached test-authoring response is not a regular file.", "TestAuthoringCacheInvalid");
        }
        try {
            return json.readerFor(TestAuthoringManifest.class).with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                    .readValue(cache.toFile());
        } catch (Exception error) {
            throw ApplicationFailure.newNonRetryableFailure("Cached test-authoring response is invalid.", "TestAuthoringCacheInvalid");
        }
    }

    private JsonNode readApiContract(Path root) {
        Path contract = root.resolve(API_CONTRACT);
        if (Files.isSymbolicLink(contract) || !Files.isRegularFile(contract)) {
            throw ApplicationFailure.newNonRetryableFailure(
                    "Test authoring requires E2B's shared .factory/api-contract.json artifact.", "ApiContractMissing");
        }
        try {
            return json.readTree(contract.toFile());
        } catch (Exception error) {
            throw ApplicationFailure.newNonRetryableFailure("The shared OpenAPI contract could not be read.", "ApiContractInvalid");
        }
    }

    private void validateAgainstPlan(ImplementationPlan plan, TestAuthoringManifest manifest) {
        try {
            // Revalidate cached responses using the same domain rules as fresh model output.
            json.writeValueAsString(manifest);
            if (!"1.0".equals(plan.schemaVersion()) || !"1.0".equals(manifest.planSchemaVersion())) {
                throw new TestAuthoringException("Test suite targets an unsupported plan schema version.", false);
            }
            // The agent validator is rerun for cached retry results through this public validation entry point.
            agent.validateManifest(plan, manifest);
        } catch (TestAuthoringException error) {
            throw ApplicationFailure.newNonRetryableFailure(error.getMessage(), "InvalidTestSuite");
        } catch (Exception error) {
            throw ApplicationFailure.newNonRetryableFailure("Cached test suite could not be validated.", "InvalidTestSuite");
        }
    }

    private void writeTestFiles(Path root, List<AuthoredTest> tests) {
        try {
            for (AuthoredTest test : tests) {
                Path target = resolveTarget(root, test.path());
                if (Files.exists(target) && Files.readString(target).equals(test.contents())) continue;
                writeAtomic(target, test.contents());
            }
        } catch (IOException error) {
            throw ApplicationFailure.newFailure("Authored test files could not be written to the run workspace.", "TestArtifactWriteFailure");
        }
    }

    private void preflight(Path root, List<AuthoredTest> tests, Persisted report) {
        for (AuthoredTest test : tests) {
            Path target = resolveTarget(root, test.path());
            Path cursor = root;
            Path relative = root.relativize(target);
            for (Path part : relative) {
                cursor = cursor.resolve(part);
                if (Files.isSymbolicLink(cursor)) {
                    throw ApplicationFailure.newNonRetryableFailure("Test artifact path crosses a symlink: " + test.path(), "TestPathRejected");
                }
            }
            if (Files.exists(target)) {
                try {
                    if (!Files.isRegularFile(target) || !Files.readString(target).equals(test.contents())) {
                        throw ApplicationFailure.newNonRetryableFailure("Refusing to overwrite an existing different test file: "
                                + test.path(), "TestArtifactConflict");
                    }
                } catch (IOException error) {
                    throw ApplicationFailure.newNonRetryableFailure("Existing test artifact could not be read: " + test.path(), "TestArtifactConflict");
                }
            }
        }
        Path metadata = root.resolve(".factory");
        Path manifest = root.resolve(MANIFEST);
        if (Files.isSymbolicLink(metadata) || Files.isSymbolicLink(manifest)) {
            throw ApplicationFailure.newNonRetryableFailure("Test manifest path is a symlink.", "TestPathRejected");
        }
        if (Files.exists(manifest)) {
            try {
                String expected = json.writerWithDefaultPrettyPrinter().writeValueAsString(report);
                if (!Files.isRegularFile(manifest) || !Files.readString(manifest).equals(expected)) {
                    throw ApplicationFailure.newNonRetryableFailure("Refusing to overwrite an existing different test-authoring manifest.",
                            "TestArtifactConflict");
                }
            } catch (IOException error) {
                throw ApplicationFailure.newNonRetryableFailure("Existing test manifest could not be read.", "TestArtifactConflict");
            }
        }
    }

    private Path resolveTarget(Path root, String relative) {
        Path target = root.resolve(relative).normalize();
        if (!target.startsWith(root) || target.equals(root)) {
            throw ApplicationFailure.newNonRetryableFailure("Test artifact path escapes the run workspace.", "TestPathRejected");
        }
        return target;
    }

    private void writeJson(Path target, Object value, String message) {
        try {
            String contents = json.writerWithDefaultPrettyPrinter().writeValueAsString(value);
            if (Files.exists(target)) {
                if (!Files.isRegularFile(target) || !Files.readString(target).equals(contents)) {
                    throw ApplicationFailure.newNonRetryableFailure("Refusing to overwrite an existing different test-authoring artifact.",
                            "TestArtifactConflict");
                }
                return;
            }
            writeAtomic(target, contents);
        } catch (ApplicationFailure error) {
            throw error;
        } catch (IOException error) {
            throw ApplicationFailure.newFailure(message, "TestArtifactWriteFailure");
        }
    }

    private void writeAtomic(Path target, String contents) throws IOException {
        Files.createDirectories(target.getParent());
        Path temporary = Files.createTempFile(target.getParent(), ".test-authoring-", ".tmp");
        try {
            Files.writeString(temporary, contents);
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private String sha256(String contents) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(contents.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException("SHA-256 is unavailable.", error);
        }
    }
}
