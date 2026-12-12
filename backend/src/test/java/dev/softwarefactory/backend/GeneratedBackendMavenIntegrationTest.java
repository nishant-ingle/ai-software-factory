package dev.softwarefactory.backend;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Proves generated CRUD source compiles, Flyway applies its schema, and its API tests pass in the shipped template. */
class GeneratedBackendMavenIntegrationTest {
    @TempDir Path temp;

    @Test
    void generatedCrudBackendRunsItsMigrationAndIntegrationSuite() throws Exception {
        Path workspace = temp.resolve("generated-book-app");
        Path template = findTemplate();
        copyTemplate(template, workspace);
        GeneratedBookFixture.generatedFiles().forEach((relative, contents) -> write(workspace.resolve(relative), contents));
        write(workspace.resolve(GeneratedBookFixture.TEST_PATH), GeneratedBookFixture.integrationTest());

        BackendBuildResult result = new MavenBackendBuildRunner("mvn", Duration.ofMinutes(4)).run(workspace);

        assertTrue(result.passed(), "Generated backend Maven checks failed:\n" + result.details());
        assertTrue(Files.readString(workspace.resolve(".factory/backend-build.log")).contains("Tests run: 1"));
    }

    private Path findTemplate() {
        Path workingDirectory = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize();
        for (Path candidate : Set.of(workingDirectory.resolve("templates/crud-app"), workingDirectory.resolve("../templates/crud-app"))) {
            if (Files.isDirectory(candidate.resolve("backend"))) return candidate.normalize();
        }
        throw new IllegalStateException("Could not locate templates/crud-app from " + workingDirectory);
    }

    private void copyTemplate(Path source, Path target) throws IOException {
        try (var paths = Files.walk(source)) {
            for (Path entry : paths.toList()) {
                Path relative = source.relativize(entry);
                if (relative.toString().isBlank()) continue;
                if (Files.isDirectory(entry)) continue;
                if (relative.startsWith("node_modules") || relative.startsWith("target") || relative.startsWith("dist")) continue;
                Path destination = target.resolve(relative.toString());
                Files.createDirectories(destination.getParent());
                Files.copy(entry, destination);
            }
        }
    }

    private void write(Path path, String content) {
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, content);
        } catch (IOException error) {
            throw new IllegalStateException("Could not prepare generated backend integration workspace.", error);
        }
    }
}
