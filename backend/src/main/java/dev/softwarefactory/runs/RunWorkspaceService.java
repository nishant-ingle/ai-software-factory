package dev.softwarefactory.runs;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Resolves the one local workspace assigned to a generation run. */
@Component
public class RunWorkspaceService {
    private final Path configuredRoot;

    public RunWorkspaceService(@Value("${factory.workspace.root:./output-projects}") String root) {
        this.configuredRoot = Path.of(root);
    }

    public Path workspaceFor(UUID runId) {
        try {
            Files.createDirectories(configuredRoot);
            Path root = configuredRoot.toAbsolutePath().normalize().toRealPath();
            Path workspace = root.resolve(runId.toString()).normalize();
            if (!root.equals(workspace.getParent()) || Files.isSymbolicLink(workspace)) {
                throw new IllegalStateException("Run workspace must be a direct, non-symlink child of the configured workspace root.");
            }
            Files.createDirectories(workspace);
            Path realWorkspace = workspace.toRealPath();
            if (!root.equals(realWorkspace.getParent())) {
                throw new IllegalStateException("Run workspace resolved outside the configured workspace root.");
            }
            return realWorkspace;
        } catch (IOException error) {
            throw new IllegalStateException("Could not prepare the workspace for run " + runId + ".", error);
        }
    }
}
