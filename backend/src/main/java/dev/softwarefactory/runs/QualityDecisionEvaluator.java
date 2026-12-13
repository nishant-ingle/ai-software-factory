package dev.softwarefactory.runs;

import dev.softwarefactory.runs.RunContracts.QualityDecision;
import dev.softwarefactory.runs.RunContracts.QualityDecisionResult;
import dev.softwarefactory.runs.RunContracts.StageResult;
import java.util.Locale;
import org.springframework.stereotype.Component;

/** Makes the quality acceptance/repair/failure decision from check evidence and remaining repair budget. */
@Component
public class QualityDecisionEvaluator {
    public QualityDecisionResult evaluate(StageResult result, int repairsCompleted, int maxRepairs) {
        if (result == null) return new QualityDecisionResult(QualityDecision.REVIEW_REQUIRED, null, "Quality produced no decision evidence.");
        if (result.passed()) return new QualityDecisionResult(QualityDecision.ACCEPTED, null, "All required quality criteria passed.");
        String owner = normalizedOwner(result.owner());
        if (owner == null) return new QualityDecisionResult(QualityDecision.REVIEW_REQUIRED, null,
                "A failed quality criterion has no single unambiguous developer owner.");
        if (repairsCompleted >= maxRepairs) return new QualityDecisionResult(QualityDecision.REPAIR_LIMIT_REACHED, owner,
                "The configured repair budget is exhausted with quality criteria still failing.");
        return new QualityDecisionResult(QualityDecision.REPAIR_REQUIRED, owner,
                "A failed quality criterion is assigned to " + owner + " and repair budget remains.");
    }

    private String normalizedOwner(String owner) {
        if (owner == null) return null;
        return switch (owner.toUpperCase(Locale.ROOT)) {
            case "BACKEND" -> "BACKEND";
            case "FRONTEND" -> "FRONTEND";
            default -> null;
        };
    }
}
