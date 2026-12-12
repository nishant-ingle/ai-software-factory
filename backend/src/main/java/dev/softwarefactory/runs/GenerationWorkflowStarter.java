package dev.softwarefactory.runs;

import dev.softwarefactory.runs.RunContracts.WorkflowInput;

public interface GenerationWorkflowStarter {
    void start(String workflowId, WorkflowInput input);
}
