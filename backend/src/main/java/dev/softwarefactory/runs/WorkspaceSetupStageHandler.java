package dev.softwarefactory.runs;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Installs a versioned CRUD baseline into a run workspace without replacing E3A artifacts. */
@Component
public class WorkspaceSetupStageHandler implements GenerationStageHandler {
    private static final String MANIFEST = ".factory/test-manifest.json";
    private static final String WORKSPACE_METADATA = ".factory/workspace.json";
    private static final Pattern SHA256 = Pattern.compile("[a-fA-F0-9]{64}");
    private static final Pattern OPENAI_KEY = Pattern.compile("sk-[A-Za-z0-9_-]{20,}");
    private static final Pattern AWS_KEY = Pattern.compile("AKIA[0-9A-Z]{16}");
    private static final Pattern GITHUB_KEY = Pattern.compile("gh[pousr]_[A-Za-z0-9]{30,}");
    private static final Pattern PRIVATE_KEY = Pattern.compile("-----BEGIN [A-Z ]*PRIVATE KEY-----");
    private static final Set<String> IGNORED_DIRECTORIES = Set.of(".git", "node_modules", "target", "dist");

    private final ObjectMapper json;
    private final Path configuredTemplateRoot;

    public WorkspaceSetupStageHandler(ObjectMapper json,
            @Value("${factory.workspace.template-root:../templates/crud-app}") String templateRoot) {
        this.json = json;
        this.configuredTemplateRoot = Path.of(templateRoot);
    }

    @Override
    public Stage stage() {
        return Stage.WORKSPACE_SETUP;
    }

    @Override
    public StageResult execute(UUID runId, Path workspace, int attempt, StageResult repairContext) {
        Path root = safeWorkspace(workspace);
        Template template = readTemplate();
        List<PreservedTest> preserved = verifyAuthoredTests(root);
        Path metadataPath = resolveWorkspacePath(root, WORKSPACE_METADATA);
        WorkspaceMetadata metadata = readOrCreateMetadata(metadataPath, runId, template, preserved);
        preflightDestinations(root, template.files());

        try {
            for (TemplateFile file : template.files()) {
                Path target = resolveWorkspacePath(root, file.path());
                if (Files.exists(target)) continue;
                Files.createDirectories(target.getParent());
                writeAtomically(target, file.contents());
            }
            if (!Files.exists(metadataPath)) writeJsonAtomically(metadataPath, metadata);
            verifyMetadata(metadataPath, runId, template, preserved);
        } catch (IOException error) {
            throw ApplicationFailure.newFailure("CRUD template could not be materialized in the run workspace.", "WorkspaceWriteFailure");
        }

        return new StageResult(true, "Prepared isolated workspace from template " + template.descriptor().templateVersion()
                + " (" + template.files().size() + " files; SHA-256 " + template.checksum()
                + "). Preserved and verified " + preserved.size() + " E3A test files byte-for-byte. Metadata: "
                + WORKSPACE_METADATA + ".", null, null);
    }

    private Path safeWorkspace(Path workspace) {
        try {
            if (Files.isSymbolicLink(workspace)) throw new IOException("workspace is a symlink");
            Path root = workspace.toRealPath();
            if (!Files.isDirectory(root)) throw new IOException("workspace is not a directory");
            return root;
        } catch (IOException error) {
            throw rejected("Run workspace is missing, unreadable, or unsafe.", "WorkspaceMissing");
        }
    }

    private Template readTemplate() {
        try {
            if (Files.isSymbolicLink(configuredTemplateRoot)) throw new IOException("template root is a symlink");
            Path root = configuredTemplateRoot.toRealPath();
            if (!Files.isDirectory(root)) throw new IOException("template root is not a directory");
            Path descriptorPath = root.resolve("template.json");
            if (Files.isSymbolicLink(descriptorPath) || !Files.isRegularFile(descriptorPath)) {
                throw new IOException("template descriptor is missing or unsafe");
            }
            TemplateDescriptor descriptor = json.readerFor(TemplateDescriptor.class)
                    .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(descriptorPath.toFile());
            if (descriptor.templateVersion() == null || !descriptor.templateVersion().matches("[0-9]+\\.[0-9]+\\.[0-9]+")
                    || !"spring-boot-react-crud".equals(descriptor.projectType())) {
                throw new IOException("template descriptor has an unsupported version or project type");
            }

            List<TemplateFile> files = new ArrayList<>();
            try (var paths = Files.walk(root)) {
                for (Path path : paths.filter(candidate -> !candidate.equals(root))
                        .sorted(Comparator.comparing(candidate -> root.relativize(candidate).toString())).toList()) {
                    String relative = root.relativize(path).toString().replace(path.getFileSystem().getSeparator(), "/");
                    if (isIgnoredPath(relative)) continue;
                    if (Files.isSymbolicLink(path)) throw new IOException("template contains a symlink");
                    if (Files.isDirectory(path)) continue;
                    if (!Files.isRegularFile(path) || !safeRelativePath(relative) || relative.startsWith(".factory/")) {
                        throw new IOException("template contains an unsupported path");
                    }
                    byte[] contents = Files.readAllBytes(path);
                    if (containsSecretFileName(relative) || containsSecret(contents)) {
                        throw new IOException("template contains a secret-bearing file or value");
                    }
                    files.add(new TemplateFile(relative, contents));
                }
            }
            if (files.isEmpty()) throw new IOException("template is empty");
            return new Template(descriptor, List.copyOf(files), templateChecksum(files));
        } catch (IOException | RuntimeException error) {
            if (error instanceof io.temporal.failure.ApplicationFailure failure) throw failure;
            throw rejected("CRUD template is missing, invalid, unsafe, or contains a secret.", "WorkspaceTemplateInvalid");
        }
    }

    private List<PreservedTest> verifyAuthoredTests(Path root) {
        Path metadataDirectory = root.resolve(".factory");
        Path manifestPath = root.resolve(MANIFEST);
        if (Files.isSymbolicLink(metadataDirectory) || !Files.isDirectory(metadataDirectory)
                || Files.isSymbolicLink(manifestPath) || !Files.isRegularFile(manifestPath)) {
            throw rejected("E3B-S1 requires E3A's .factory/test-manifest.json before workspace setup.", "TestManifestMissing");
        }
        try {
            Persisted manifest = json.readerFor(Persisted.class).with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                    .readValue(manifestPath.toFile());
            if (!"1.0".equals(manifest.schemaVersion()) || manifest.tests() == null || manifest.tests().isEmpty()) {
                throw new IOException("invalid test manifest schema");
            }
            Set<String> paths = new HashSet<>();
            List<PreservedTest> verified = new ArrayList<>();
            for (Artifact artifact : manifest.tests()) {
                if (artifact == null || !safeRelativePath(artifact.path()) || !SHA256.matcher(nullToEmpty(artifact.sha256())).matches()
                        || !paths.add(artifact.path())) throw new IOException("invalid test artifact record");
                Path file = resolveWorkspacePath(root, artifact.path());
                if (Files.isSymbolicLink(file) || !Files.isRegularFile(file)) throw new IOException("test artifact is missing or unsafe");
                byte[] contents = Files.readAllBytes(file);
                String actualHash = sha256(contents);
                if (!actualHash.equalsIgnoreCase(artifact.sha256()) || containsSecret(contents)) {
                    throw new IOException("test artifact checksum does not match or contains a secret");
                }
                verified.add(new PreservedTest(artifact.path(), actualHash));
            }
            return List.copyOf(verified);
        } catch (IOException | RuntimeException error) {
            if (error instanceof io.temporal.failure.ApplicationFailure failure) throw failure;
            throw rejected("E3A test artifacts are invalid or changed since test authoring.", "TestArtifactVerificationFailed");
        }
    }

    private void preflightDestinations(Path root, List<TemplateFile> files) {
        for (TemplateFile file : files) {
            Path target = resolveWorkspacePath(root, file.path());
            Path cursor = root;
            for (Path segment : root.relativize(target.getParent())) {
                cursor = cursor.resolve(segment);
                if (Files.exists(cursor) && !Files.isDirectory(cursor)) {
                    throw rejected("A non-directory blocks template destination: " + file.path(), "WorkspaceTemplateConflict");
                }
            }
            if (Files.isSymbolicLink(target)) throw rejected("Template destination is a symlink: " + file.path(), "WorkspacePathRejected");
            if (Files.exists(target)) {
                try {
                    if (!Files.isRegularFile(target) || !MessageDigest.isEqual(Files.readAllBytes(target), file.contents())) {
                        throw rejected("Template conflicts with an existing run artifact: " + file.path(), "WorkspaceTemplateConflict");
                    }
                } catch (IOException error) {
                    throw rejected("Template destination cannot be read safely: " + file.path(), "WorkspacePathRejected");
                }
            }
        }
    }

    private WorkspaceMetadata readOrCreateMetadata(Path path, UUID runId, Template template, List<PreservedTest> preserved) {
        if (Files.exists(path)) {
            if (Files.isSymbolicLink(path) || !Files.isRegularFile(path)) {
                throw rejected("Workspace metadata path is unsafe.", "WorkspaceMetadataInvalid");
            }
            try {
                WorkspaceMetadata existing = json.readerFor(WorkspaceMetadata.class)
                        .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(path.toFile());
                if (!metadataMatches(existing, runId, template, preserved)) {
                    throw rejected("Existing workspace metadata does not match this run and template.", "WorkspaceMetadataConflict");
                }
                return existing;
            } catch (IOException error) {
                throw rejected("Existing workspace metadata is malformed.", "WorkspaceMetadataInvalid");
            }
        }
        return new WorkspaceMetadata("1.0", runId.toString(), template.descriptor().templateVersion(), template.descriptor().projectType(),
                template.checksum(), template.files().size(), Instant.now().toString(), preserved);
    }

    private void verifyMetadata(Path path, UUID runId, Template template, List<PreservedTest> preserved) throws IOException {
        WorkspaceMetadata current = json.readerFor(WorkspaceMetadata.class)
                .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(path.toFile());
        if (!metadataMatches(current, runId, template, preserved)) {
            throw rejected("Workspace metadata failed its post-write verification.", "WorkspaceMetadataInvalid");
        }
    }

    private boolean metadataMatches(WorkspaceMetadata metadata, UUID runId, Template template, List<PreservedTest> preserved) {
        return metadata != null && "1.0".equals(metadata.schemaVersion()) && runId.toString().equals(metadata.runId())
                && template.descriptor().templateVersion().equals(metadata.templateVersion())
                && template.descriptor().projectType().equals(metadata.projectType())
                && template.checksum().equals(metadata.templateChecksum()) && template.files().size() == metadata.fileCount()
                && preserved.equals(metadata.preservedTests());
    }

    private void writeJsonAtomically(Path target, WorkspaceMetadata metadata) throws IOException {
        writeAtomically(target, json.writerWithDefaultPrettyPrinter().writeValueAsBytes(metadata));
    }

    private void writeAtomically(Path target, byte[] contents) throws IOException {
        Files.createDirectories(target.getParent());
        Path temporary = Files.createTempFile(target.getParent(), ".workspace-setup-", ".tmp");
        try {
            Files.write(temporary, contents, StandardOpenOption.TRUNCATE_EXISTING);
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException error) {
                Files.move(temporary, target);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private Path resolveWorkspacePath(Path root, String relative) {
        if (!safeRelativePath(relative)) throw rejected("Unsafe workspace-relative path.", "WorkspacePathRejected");
        Path target = root.resolve(relative).normalize();
        if (!target.startsWith(root) || target.equals(root)) throw rejected("Workspace path escaped its run directory.", "WorkspacePathRejected");
        Path cursor = root;
        for (Path segment : root.relativize(target)) {
            cursor = cursor.resolve(segment);
            if (Files.isSymbolicLink(cursor)) throw rejected("Workspace path crosses a symlink.", "WorkspacePathRejected");
        }
        return target;
    }

    private boolean safeRelativePath(String value) {
        if (value == null || value.isBlank() || value.startsWith("/") || value.contains("\\")
                || value.contains(":") || value.contains("\u0000")) return false;
        for (String part : value.split("/", -1)) if (part.isBlank() || part.equals(".") || part.equals("..")) return false;
        return true;
    }

    private boolean isIgnoredPath(String relative) {
        for (String part : relative.split("/")) if (IGNORED_DIRECTORIES.contains(part)) return true;
        return false;
    }

    private boolean containsSecretFileName(String relative) {
        String file = relative.substring(relative.lastIndexOf('/') + 1).toLowerCase(java.util.Locale.ROOT);
        return (file.startsWith(".env") && !Set.of(".env.example", ".env.sample", ".env.template").contains(file))
                || file.endsWith(".pem") || file.endsWith(".key") || file.endsWith(".p12") || file.endsWith(".pfx");
    }

    private boolean containsSecret(byte[] contents) {
        String text = new String(contents, StandardCharsets.UTF_8);
        return OPENAI_KEY.matcher(text).find() || AWS_KEY.matcher(text).find() || GITHUB_KEY.matcher(text).find()
                || PRIVATE_KEY.matcher(text).find();
    }

    private String templateChecksum(List<TemplateFile> files) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (TemplateFile file : files) {
                digest.update(file.path().getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
                digest.update(file.contents());
                digest.update((byte) 0);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the Java runtime.", impossible);
        }
    }

    private String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the Java runtime.", impossible);
        }
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private ApplicationFailure rejected(String message, String type) {
        return ApplicationFailure.newNonRetryableFailure(message, type);
    }

    private record TemplateDescriptor(String templateVersion, String projectType) {}
    private record TemplateFile(String path, byte[] contents) {}
    private record Template(TemplateDescriptor descriptor, List<TemplateFile> files, String checksum) {}
    private record PreservedTest(String path, String sha256) {}
    private record WorkspaceMetadata(String schemaVersion, String runId, String templateVersion, String projectType,
            String templateChecksum, int fileCount, String preparedAt, List<PreservedTest> preservedTests) {}
}
