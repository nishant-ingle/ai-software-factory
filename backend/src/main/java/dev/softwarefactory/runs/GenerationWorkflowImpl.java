package dev.softwarefactory.runs;

import dev.softwarefactory.runs.RunContracts.Stage;
import dev.softwarefactory.runs.RunContracts.StageResult;
import dev.softwarefactory.runs.RunContracts.StageDisposition;
import dev.softwarefactory.runs.RunContracts.WorkflowInput;
import dev.softwarefactory.runs.RunContracts.QualityDecision;
import dev.softwarefactory.runs.RunContracts.QualityDecisionResult;
import io.temporal.activity.ActivityOptions;
import io.temporal.common.RetryOptions;
import io.temporal.failure.ActivityFailure;
import io.temporal.failure.ApplicationFailure;
import io.temporal.workflow.Workflow;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

public class GenerationWorkflowImpl implements GenerationWorkflow {
    private static final org.slf4j.Logger LOG = Workflow.getLogger(GenerationWorkflowImpl.class);
    private GenerationActivities activities;
    private final List<Stage> completed = new ArrayList<>();
    private final QualityDecisionEvaluator qualityDecisions = new QualityDecisionEvaluator();
    private java.util.UUID runId;
    private String status = "QUEUED";
    private Stage currentStage;
    private int repairAttempts;

    @Override
    public void run(WorkflowInput input) {
        runId = input.runId();
        activities = Workflow.newActivityStub(GenerationActivities.class,
                ActivityOptions.newBuilder()
                        .setStartToCloseTimeout(Duration.ofMinutes(30))
                        .setRetryOptions(RetryOptions.newBuilder().setMaximumAttempts(input.activityMaxAttempts()).build())
                        .build());
        status = "RUNNING";
        try {
            activities.startRun(runId);
            int preflightVersion = Workflow.getVersion("e8-preflight-gate", Workflow.DEFAULT_VERSION, 1);
            if (preflightVersion == 1) {
                StageResult preflight = execute(Stage.PREFLIGHT, 1);
                if (preflight.disposition() == StageDisposition.NOT_DELIVERABLE) {
                    status = "NOT_DELIVERABLE";
                    activities.markNotDeliverable(runId, safe(preflight.summary()));
                    return;
                }
            }
            for (Stage stage : List.of(Stage.PLAN, Stage.TEST_AUTHORING, Stage.BACKEND, Stage.FRONTEND)) {
                if (stage == Stage.BACKEND) {
                    int workspaceSetupVersion = Workflow.getVersion("e3b-workspace-setup", Workflow.DEFAULT_VERSION, 1);
                    if (workspaceSetupVersion == 1) execute(Stage.WORKSPACE_SETUP, 1);
                }
                execute(stage, 1);
            }
            for (int attempt = 1; attempt <= input.maxRepairs() + 1; attempt++) {
                repairAttempts = attempt - 1;
                StageResult result = execute(Stage.QUALITY, attempt);
                QualityDecisionResult decision = qualityDecisions.evaluate(result, repairAttempts, input.maxRepairs());
                activities.recordQualityDecision(runId, attempt, decision);
                if (decision.decision() == QualityDecision.ACCEPTED) {
                    status = "COMPLETED"; activities.finishRun(runId); return;
                }
                if (decision.decision() == QualityDecision.REPAIR_LIMIT_REACHED)
                    throw ApplicationFailure.newNonRetryableFailure(decision.reason() + " " + safe(result.summary()), "QualityRepairLimit");
                if (decision.decision() == QualityDecision.REVIEW_REQUIRED)
                    throw ApplicationFailure.newNonRetryableFailure(decision.reason() + " " + safe(result.summary()), "UnassignedQualityFailure");
                Stage repairStage = ownerStage(decision.owner());
                activities.recordRepair(runId, attempt, repairStage.name(), "RUNNING", result.failedCriterion(), result.summary(), null);
                try {
                    StageResult repair = execute(repairStage, attempt + 1,
                            new StageResult(false, result.summary(), repairStage.name(), result.failedCriterion()));
                    activities.recordRepair(runId, attempt, repairStage.name(), "COMPLETED", result.failedCriterion(), result.summary(), repair.summary());
                } catch (RuntimeException repairError) {
                    activities.recordRepair(runId, attempt, repairStage.name(), "FAILED", result.failedCriterion(), result.summary(),
                            safe(repairError.getMessage()));
                    throw repairError;
                }
                repairAttempts = attempt;
            }
        } catch (RuntimeException error) {
            status = "FAILED";
            String failureSummary = error instanceof ActivityFailure activityFailure
                    ? activityFailureSummary(activityFailure) : safe(error.getMessage());
            LOG.warn("Generation run {} failed at {}: {}", runId, currentStage, oneLine(failureSummary));
            activities.failRun(runId, currentStage,
                    failureSummary);
            throw error;
        }
    }

    private StageResult execute(Stage stage, int attempt) {
        return execute(stage, attempt, null);
    }

    private StageResult execute(Stage stage, int attempt, StageResult repairContext) {
        currentStage = stage;
        activities.startStage(runId, stage, attempt);
        StageResult result;
        try {
            result = activities.executeStage(runId, stage, attempt, repairContext);
        } catch (ActivityFailure error) {
            activities.finishStage(runId, stage, attempt, new StageResult(false, activityFailureSummary(error), null, null));
            throw error;
        }
        activities.finishStage(runId, stage, attempt, result);
        if (!result.passed() && stage != Stage.QUALITY
                && !(stage == Stage.PREFLIGHT && result.disposition() == StageDisposition.NOT_DELIVERABLE)) {
            throw ApplicationFailure.newNonRetryableFailure(safe(result.summary()), "GenerationStageFailure");
        }
        if (result.passed() && !completed.contains(stage)) completed.add(stage);
        return result;
    }

    private Stage ownerStage(String owner) {
        if ("BACKEND".equalsIgnoreCase(owner)) return Stage.BACKEND;
        if ("FRONTEND".equalsIgnoreCase(owner)) return Stage.FRONTEND;
        return null;
    }

    private String activityFailureSummary(ActivityFailure error) {
        Throwable cause = error;
        while (cause.getCause() != null && cause.getCause() != cause) cause = cause.getCause();
        String message = cause.getMessage();
        return safe(message == null || message.isBlank() ? "Stage activity failed after bounded retries." : message);
    }

    private String safe(String value) {
        if (value == null || value.isBlank()) return "Workflow stage failed. Check worker logs for details.";
        String sanitized = value.replaceAll("(?i)(api[_ -]?key|token|password)\\s*[:=]\\s*[^ ,;]+", "$1=[redacted]");
        return sanitized.substring(0, Math.min(800, sanitized.length()));
    }

    private String oneLine(String value) {
        String normalized = value == null ? "Workflow stage failed." : value.replaceAll("\\s+", " ").trim();
        return normalized.substring(0, Math.min(320, normalized.length()));
    }

    @Override
    public Progress progress() {
        return new Progress(runId, status, currentStage, List.copyOf(completed), repairAttempts);
    }
}
