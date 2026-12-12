package dev.softwarefactory.planning;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class PlannerProfileLoader {
    private final Path configuredRoot;
    private final Path sharedInstructionsPath;

    public PlannerProfileLoader(@Value("${factory.agents.root:../agents}") String agentsRoot,
            @Value("${factory.instructions.shared:../AGENTS.md}") String sharedInstructions) {
        this.configuredRoot = Path.of(agentsRoot);
        this.sharedInstructionsPath = Path.of(sharedInstructions);
    }

    public String load() {
        List<Path> candidates = List.of(
                configuredRoot.resolve("planner/AGENTS.md"),
                Path.of("agents/planner/AGENTS.md"),
                Path.of("../agents/planner/AGENTS.md"));
        String shared = readSharedInstructions();
        for (Path candidate : candidates) {
            if (!Files.isRegularFile(candidate)) continue;
            try {
                return "## Shared repository instructions\n" + shared + "\n## Planner role instructions\n"
                        + Files.readString(candidate);
            } catch (IOException error) {
                throw new PlanningException("Planner role instructions could not be read.", false, error);
            }
        }
        throw new PlanningException("Planner role instructions were not found. Set FACTORY_AGENTS_ROOT to the agents directory.", false);
    }

    private String readSharedInstructions() {
        List<Path> candidates = List.of(sharedInstructionsPath, Path.of("AGENTS.md"), Path.of("../AGENTS.md"));
        for (Path candidate : candidates) {
            if (!Files.isRegularFile(candidate)) continue;
            try {
                return Files.readString(candidate);
            } catch (IOException error) {
                throw new PlanningException("Shared repository instructions could not be read.", false, error);
            }
        }
        throw new PlanningException("Shared AGENTS.md instructions were not found. Set FACTORY_SHARED_INSTRUCTIONS to the repository AGENTS.md file.", false);
    }
}
