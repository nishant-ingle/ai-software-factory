package dev.softwarefactory.runs;

import java.util.UUID;

public final class RunContracts {
    private RunContracts() {}

    public enum Stage { PREFLIGHT, PLAN, TEST_AUTHORING, WORKSPACE_SETUP, BACKEND, FRONTEND, QUALITY }
    public enum StageStatus { PENDING, RUNNING, COMPLETED, FAILED, BLOCKED }
    public enum StageDisposition { NORMAL, NOT_DELIVERABLE }
    public enum QualityDecision { ACCEPTED, REPAIR_REQUIRED, REPAIR_LIMIT_REACHED, REVIEW_REQUIRED }
    public record WorkflowInput(UUID runId, UUID sessionId, int version, int activityMaxAttempts, int maxRepairs) {}
    public record StageResult(boolean passed, String summary, String owner, String failedCriterion, StageDisposition disposition) {
        public StageResult(boolean passed, String summary, String owner, String failedCriterion) {
            this(passed, summary, owner, failedCriterion, StageDisposition.NORMAL);
        }
        public StageResult {
            disposition = disposition == null ? StageDisposition.NORMAL : disposition;
        }
    }
    public record QualityDecisionResult(QualityDecision decision, String owner, String reason) {}
}
