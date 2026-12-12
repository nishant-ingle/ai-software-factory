package dev.softwarefactory.runs;

import dev.softwarefactory.runs.RunContracts.Stage;
import dev.softwarefactory.runs.RunContracts.StageResult;
import java.nio.file.Path;
import java.util.UUID;

/** Plug-in boundary implemented by E2B/E3B/E3A/E4 activities as those epics land. */
public interface GenerationStageHandler {
    Stage stage();
    StageResult execute(UUID runId, Path workspace, int attempt, StageResult repairContext);
}
