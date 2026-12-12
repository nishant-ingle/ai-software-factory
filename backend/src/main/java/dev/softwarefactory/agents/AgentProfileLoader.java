package dev.softwarefactory.agents;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class AgentProfileLoader {
    private final Path configuredRoot;
    private final Path sharedInstructionsPath;

    public AgentProfileLoader(@Value("${factory.agents.root:../agents}") String agentsRoot,
            @Value("${factory.instructions.shared:../AGENTS.md}") String sharedInstructions) {
        this.configuredRoot = Path.of(agentsRoot);
        this.sharedInstructionsPath = Path.of(sharedInstructions);
    }

    public String load(String role) {
        if (role == null || !role.matches("[a-z][a-z0-9-]*")) {
            throw new IllegalArgumentException("Agent role must be a lowercase directory name.");
        }
        String shared = readSharedInstructions();
        for (Path candidate : List.of(configuredRoot.resolve(role).resolve("AGENTS.md"),
                Path.of("agents", role, "AGENTS.md"), Path.of("..", "agents", role, "AGENTS.md"))) {
            if (!Files.isRegularFile(candidate)) continue;
            try {
                return "## Shared repository instructions\n" + shared + "\n## " + role + " role instructions\n"
                        + Files.readString(candidate);
            } catch (IOException error) {
                throw new IllegalStateException("Instructions for agent role '" + role + "' could not be read.", error);
            }
        }
        throw new IllegalStateException("Instructions for agent role '" + role
                + "' were not found. Set FACTORY_AGENTS_ROOT to the agents directory.");
    }

    private String readSharedInstructions() {
        for (Path candidate : List.of(sharedInstructionsPath, Path.of("AGENTS.md"), Path.of("../AGENTS.md"))) {
            if (!Files.isRegularFile(candidate)) continue;
            try {
                return Files.readString(candidate);
            } catch (IOException error) {
                throw new IllegalStateException("Shared AGENTS.md instructions could not be read.", error);
            }
        }
        throw new IllegalStateException("Shared AGENTS.md instructions were not found. Set FACTORY_SHARED_INSTRUCTIONS to the repository AGENTS.md file.");
    }
}
