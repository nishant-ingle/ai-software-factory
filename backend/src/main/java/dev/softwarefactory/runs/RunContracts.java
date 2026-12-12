package dev.softwarefactory.runs;

import java.util.UUID;

public final class RunContracts {
    private RunContracts() {}

    public enum Stage { PLAN, TEST_AUTHORING, WORKSPACE_SETUP, BACKEND, FRONTEND, QUALITY }
    public enum StageStatus { PENDING, RUNNING, COMPLETED, FAILED }
    public record WorkflowInput(UUID runId, UUID sessionId, int version, int activityMaxAttempts, int maxRepairs) {}
    public record StageResult(boolean passed, String summary, String owner, String failedCriterion) {}
}
