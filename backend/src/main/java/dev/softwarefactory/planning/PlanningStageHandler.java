package dev.softwarefactory.planning;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.requirements.RequirementDraft;
import dev.softwarefactory.runs.GenerationStageHandler;
import dev.softwarefactory.runs.RunContracts.Stage;
import dev.softwarefactory.runs.RunContracts.StageResult;
import io.temporal.failure.ApplicationFailure;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class PlanningStageHandler implements GenerationStageHandler {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final PlannerAgent planner;
    private final PlanValidator validator;

    public PlanningStageHandler(JdbcTemplate db, ObjectMapper json, PlannerAgent planner, PlanValidator validator) {
        this.db = db;
        this.json = json;
        this.planner = planner;
        this.validator = validator;
    }

    @Override
    public Stage stage() {
        return Stage.PLAN;
    }

    @Override
    public StageResult execute(UUID runId, Path workspace, int attempt, StageResult repairContext) {
        RequirementDraft confirmed = loadConfirmedSnapshot(runId);
        ImplementationPlan plan;
        try {
            plan = planner.createPlan(confirmed);
        } catch (PlanningException error) {
            if (error.retryable()) throw ApplicationFailure.newFailure(error.getMessage(), "PlannerProviderFailure");
            throw ApplicationFailure.newNonRetryableFailure(error.getMessage(), "InvalidPlan");
        }
        writeArtifact(workspace, plan);
        if (validator.hasBlockingRequirements(plan)) {
            return new StageResult(false,
                    "Planning found " + plan.blockers().size() + " blocking item(s); see .factory/plan.json in the run workspace.",
                    null, "E2B reported implementation blockers.");
        }
        return new StageResult(true, "Validated implementation plan saved to .factory/plan.json.", null, null);
    }

    private RequirementDraft loadConfirmedSnapshot(UUID runId) {
        List<Map<String, Object>> rows = db.queryForList("""
                SELECT snapshot.draft_json AS "draft_json"
                FROM generation_run run
                JOIN confirmed_submission submission ON submission.session_id=run.session_id AND submission.version=run.version
                JOIN requirement_snapshot snapshot ON snapshot.session_id=run.session_id AND snapshot.version=run.version
                WHERE run.id=?
                """, runId.toString());
        if (rows.isEmpty()) throw ApplicationFailure.newNonRetryableFailure(
                "Planner could not find the confirmed requirements snapshot for this run.", "ConfirmedSnapshotMissing");
        try {
            return json.readValue((String) rows.getFirst().get("draft_json"), RequirementDraft.class);
        } catch (Exception error) {
            throw ApplicationFailure.newNonRetryableFailure("Confirmed requirements snapshot could not be read as a valid draft.",
                    "ConfirmedSnapshotInvalid");
        }
    }

    private void writeArtifact(Path workspace, ImplementationPlan plan) {
        Path metadata = workspace.resolve(".factory");
        Path temporary = null;
        try {
            Files.createDirectories(metadata);
            temporary = Files.createTempFile(metadata, "plan-", ".tmp");
            Files.writeString(temporary, json.writerWithDefaultPrettyPrinter().writeValueAsString(plan));
            try {
                Files.move(temporary, metadata.resolve("plan.json"), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, metadata.resolve("plan.json"), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException error) {
            throw ApplicationFailure.newFailure("Validated plan could not be saved to the run workspace.", "PlanArtifactWriteFailure");
        } finally {
            if (temporary != null) {
                try { Files.deleteIfExists(temporary); } catch (IOException ignored) { /* best-effort cleanup */ }
            }
        }
    }
}
