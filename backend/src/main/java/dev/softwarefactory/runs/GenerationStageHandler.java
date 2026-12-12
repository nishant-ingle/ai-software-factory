package dev.softwarefactory.runs;

import dev.softwarefactory.runs.RunContracts.Stage;
import dev.softwarefactory.runs.RunContracts.StageResult;
import java.nio.file.Path;
import java.util.UUID;

/** Plug-in boundary implemented by the E2B planner and downstream stage agents. */
public interface GenerationStageHandler {
    Stage stage();
    StageResult execute(UUID runId, Path workspace, int attempt, StageResult repairContext);
}
