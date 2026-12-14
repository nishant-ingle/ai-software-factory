package dev.softwarefactory.runs;

import dev.softwarefactory.runs.RunContracts.Stage;
import dev.softwarefactory.runs.RunContracts.StageResult;
import dev.softwarefactory.runs.RunContracts.QualityDecisionResult;
import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;
import java.util.UUID;

@ActivityInterface
public interface GenerationActivities {
    @ActivityMethod void startRun(UUID runId);
    @ActivityMethod void startStage(UUID runId, Stage stage, int attempt);
    @ActivityMethod StageResult executeStage(UUID runId, Stage stage, int attempt, StageResult repairContext);
    @ActivityMethod void finishStage(UUID runId, Stage stage, int attempt, StageResult result);
    @ActivityMethod void recordRepair(UUID runId, int repairNumber, String owner, String status,
            String failedCriterion, String failureSummary, String outcomeSummary);
    @ActivityMethod void recordQualityDecision(UUID runId, int qualityAttempt, QualityDecisionResult decision);
    @ActivityMethod void finishRun(UUID runId);
    @ActivityMethod void markNotDeliverable(UUID runId, String safeSummary);
    @ActivityMethod void failRun(UUID runId, Stage stage, String safeSummary);
}
