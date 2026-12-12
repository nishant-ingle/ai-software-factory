package dev.softwarefactory.runs;

import io.temporal.workflow.QueryMethod;
import io.temporal.workflow.WorkflowInterface;
import io.temporal.workflow.WorkflowMethod;
import java.util.List;
import java.util.UUID;
import dev.softwarefactory.runs.RunContracts.Stage;
import dev.softwarefactory.runs.RunContracts.WorkflowInput;

@WorkflowInterface
public interface GenerationWorkflow {
    @WorkflowMethod
    void run(WorkflowInput input);

    @QueryMethod
    Progress progress();

    record Progress(UUID runId, String status, Stage currentStage, List<Stage> completedStages, int repairAttempts) {}
}
