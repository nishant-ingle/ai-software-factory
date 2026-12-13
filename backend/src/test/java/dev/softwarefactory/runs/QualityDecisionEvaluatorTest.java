package dev.softwarefactory.runs;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.softwarefactory.runs.RunContracts.QualityDecision;
import dev.softwarefactory.runs.RunContracts.StageResult;
import org.junit.jupiter.api.Test;

class QualityDecisionEvaluatorTest {
    private final QualityDecisionEvaluator evaluator = new QualityDecisionEvaluator();

    @Test void acceptsOnlyPassingEvidence() {
        assertEquals(QualityDecision.ACCEPTED, evaluator.evaluate(new StageResult(true, "passed", null, null), 0, 2).decision());
    }

    @Test void requestsRepairOnlyForAssignedFailuresWithBudgetRemaining() {
        assertEquals(QualityDecision.REPAIR_REQUIRED,
                evaluator.evaluate(new StageResult(false, "failed", "backend", "criterion"), 0, 2).decision());
    }

    @Test void requiresReviewForUnassignedFailureAndExhaustedBudgetForAssignedFailure() {
        assertEquals(QualityDecision.REVIEW_REQUIRED,
                evaluator.evaluate(new StageResult(false, "integration failed", null, "integration"), 0, 2).decision());
        assertEquals(QualityDecision.REPAIR_LIMIT_REACHED,
                evaluator.evaluate(new StageResult(false, "still failing", "FRONTEND", "criterion"), 2, 2).decision());
    }
}
