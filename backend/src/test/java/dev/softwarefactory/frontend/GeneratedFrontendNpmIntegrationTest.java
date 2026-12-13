package dev.softwarefactory.frontend;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.backend.BackendApiContractWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Proves the contract client, generated React CRUD screens, and authored tests build in the shipped template. */
class GeneratedFrontendNpmIntegrationTest {
    @TempDir Path temp;

    @Test
    void generatedCrudFrontendPassesAuthoredTestsAndViteBuild() throws Exception {
        UUID runId = UUID.randomUUID();
        Path workspace = temp.resolve("generated-books-app");
        copyTemplate(findTemplate(), workspace);
        ObjectMapper json = new ObjectMapper();
        FrontendWorkspaceFixture.prepare(workspace, runId, json);
        String client = new FrontendApiClientWriter(json).create(
                new BackendApiContractWriter(json).create(GeneratedBookFrontendFixture.plan()));
        FrontendWorkspaceFixture.write(workspace, FrontendSourceValidator.API_CLIENT, client);
        new FrontendCrudScaffoldWriter(json).create(GeneratedBookFrontendFixture.plan(),
                new BackendApiContractWriter(json).create(GeneratedBookFrontendFixture.plan()))
                .forEach((path, source) -> writeUnchecked(workspace, path, source));
        GeneratedBookFrontendFixture.generatedFiles().forEach((path, source) -> writeUnchecked(workspace, path, source));

        FrontendBuildResult result = new NpmFrontendBuildRunner("npm", Duration.ofMinutes(4)).run(workspace);

        assertTrue(result.passed(), "Generated frontend checks failed:\n" + result.details());
        String log = Files.readString(workspace.resolve(".factory/frontend-build.log"));
        assertTrue(log.contains("Test Files  3 passed"), log);
        assertTrue(log.contains("built in"), log);
    }

    private Path findTemplate() {
        Path cwd = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize();
        for (Path candidate : Set.of(cwd.resolve("templates/crud-app"), cwd.resolve("../templates/crud-app"))) {
            if (Files.isDirectory(candidate.resolve("frontend"))) return candidate.normalize();
        }
        throw new IllegalStateException("Could not locate templates/crud-app from " + cwd);
    }

    private void copyTemplate(Path source, Path target) throws IOException {
        try (var paths = Files.walk(source)) {
            for (Path entry : paths.toList()) {
                Path relative = source.relativize(entry);
                if (relative.toString().isBlank() || Files.isDirectory(entry) || relative.startsWith("node_modules")
                        || relative.startsWith("target") || relative.startsWith("dist")) continue;
                Path destination = target.resolve(relative.toString());
                Files.createDirectories(destination.getParent());
                Files.copy(entry, destination);
            }
        }
    }

    private void writeUnchecked(Path workspace, String path, String source) {
        try {
            FrontendWorkspaceFixture.write(workspace, path, source);
        } catch (Exception error) {
            throw new IllegalStateException("Could not prepare generated frontend integration workspace.", error);
        }
    }
}
