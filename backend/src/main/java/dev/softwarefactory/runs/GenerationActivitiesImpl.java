package dev.softwarefactory.runs;

import dev.softwarefactory.runs.RunContracts.Stage;
import dev.softwarefactory.runs.RunContracts.StageResult;
import dev.softwarefactory.runs.RunContracts.StageDisposition;
import dev.softwarefactory.runs.RunContracts.QualityDecisionResult;
import io.temporal.failure.ApplicationFailure;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class GenerationActivitiesImpl implements GenerationActivities {
    private final JdbcTemplate db;
    private final RunWorkspaceService workspaces;
    private final QualityReportService qualityReports;
    private final Map<Stage, GenerationStageHandler> handlers;

    public GenerationActivitiesImpl(JdbcTemplate db, RunWorkspaceService workspaces, List<GenerationStageHandler> handlers) {
        this(db, workspaces, handlers, new QualityReportService(db, workspaces, new ObjectMapper()));
    }

    @Autowired
    public GenerationActivitiesImpl(JdbcTemplate db, RunWorkspaceService workspaces, List<GenerationStageHandler> handlers,
            QualityReportService qualityReports) {
        this.db = db;
        this.workspaces = workspaces;
        this.qualityReports = qualityReports;
        this.handlers = handlers.stream().collect(Collectors.toMap(GenerationStageHandler::stage, Function.identity()));
    }

    @Override public void startRun(UUID runId) {
        db.update("UPDATE generation_run SET status='RUNNING',error_summary=NULL,updated_at=? WHERE id=? AND status='QUEUED'",
                Timestamp.from(Instant.now()), runId.toString());
    }

    @Override public void startStage(UUID runId, Stage stage, int attempt) {
        Timestamp now = Timestamp.from(Instant.now());
        db.update("UPDATE generation_run SET current_stage=?,updated_at=? WHERE id=?", stage.name(), now, runId.toString());
        db.update("MERGE INTO generation_stage(run_id,stage,attempt,status,started_at,completed_at,error_summary) KEY(run_id,stage,attempt) VALUES(?,?,?,'RUNNING',?,NULL,NULL)",
                runId.toString(), stage.name(), attempt, now);
    }

    @Override public StageResult executeStage(UUID runId, Stage stage, int attempt, StageResult repairContext) {
        GenerationStageHandler handler = handlers.get(stage);
        if (handler == null) {
            throw ApplicationFailure.newNonRetryableFailure(
                    "Stage " + stage + " is not configured yet. Its owning epic must register a GenerationStageHandler.",
                    "StageNotConfigured");
        }
        Path workspace = stage == Stage.PREFLIGHT ? workspaces.workspacePathFor(runId) : workspaces.workspaceFor(runId);
        return handler.execute(runId, workspace, attempt, repairContext);
    }

    @Override public void finishStage(UUID runId, Stage stage, int attempt, StageResult result) {
        String status = result.disposition() == StageDisposition.NOT_DELIVERABLE ? "BLOCKED"
                : result.passed() ? "COMPLETED" : "FAILED";
        String summary = result.passed() ? null : safe(result.summary());
        db.update("UPDATE generation_stage SET status=?,completed_at=?,error_summary=? WHERE run_id=? AND stage=? AND attempt=?",
                status, Timestamp.from(Instant.now()), summary, runId.toString(), stage.name(), attempt);
        if (!result.passed()) db.update("UPDATE generation_run SET error_summary=?,updated_at=? WHERE id=?",
                summary, Timestamp.from(Instant.now()), runId.toString());
    }

    @Override public void recordRepair(UUID runId, int repairNumber, String owner, String status,
            String failedCriterion, String failureSummary, String outcomeSummary) {
        Timestamp now = Timestamp.from(Instant.now());
        if ("RUNNING".equals(status)) {
            db.update("MERGE INTO generation_repair(run_id,repair_number,owner,status,failed_criterion,failure_summary,outcome_summary,started_at,completed_at) KEY(run_id,repair_number) VALUES(?,?,?,?,?,?,NULL,?,NULL)",
                    runId.toString(), repairNumber, owner, status, clip(failedCriterion, 1000), clip(safe(failureSummary), 8000), now);
        } else {
            db.update("UPDATE generation_repair SET status=?,outcome_summary=?,completed_at=? WHERE run_id=? AND repair_number=?",
                    status, clip(safe(outcomeSummary), 1000), now, runId.toString(), repairNumber);
        }
    }

    @Override public void recordQualityDecision(UUID runId, int qualityAttempt, QualityDecisionResult decision) {
        db.update("MERGE INTO generation_quality_decision(run_id,quality_attempt,decision,owner,reason,evaluated_at) KEY(run_id,quality_attempt) VALUES(?,?,?,?,?,?)",
                runId.toString(), qualityAttempt, decision.decision().name(), decision.owner(), clip(safe(decision.reason()), 1000), Timestamp.from(Instant.now()));
    }

    @Override public void finishRun(UUID runId) {
        qualityReports.generate(runId, "COMPLETED", null);
        db.update("UPDATE generation_run SET status='COMPLETED',current_stage=NULL,error_summary=NULL,updated_at=? WHERE id=?",
                Timestamp.from(Instant.now()), runId.toString());
    }

    @Override public void markNotDeliverable(UUID runId, String safeSummary) {
        db.update("UPDATE generation_run SET status='NOT_DELIVERABLE',current_stage='PREFLIGHT',error_summary=?,updated_at=? WHERE id=?",
                safe(safeSummary), Timestamp.from(Instant.now()), runId.toString());
    }

    @Override public void failRun(UUID runId, Stage stage, String safeSummary) {
        db.update("UPDATE generation_run SET status='FAILED',current_stage=?,error_summary=?,updated_at=? WHERE id=?",
                stage == null ? null : stage.name(), safe(safeSummary), Timestamp.from(Instant.now()), runId.toString());
        // The run's terminal state must not depend on workspace availability. A report failure
        // can be retried, but the dashboard should never leave a failed workflow looking active.
        if (stage != Stage.PREFLIGHT) qualityReports.generate(runId, "FAILED", safe(safeSummary));
    }

    private String safe(String value) {
        if (value == null || value.isBlank()) return "Workflow stage failed. Check worker logs for details.";
        String sanitized = value.replaceAll("(?i)(api[_ -]?key|token|password)\\s*[:=]\\s*[^ ,;]+", "$1=[redacted]");
        return sanitized.substring(0, Math.min(800, sanitized.length()));
    }
    private String clip(String value, int limit) { return value == null ? null : value.substring(0, Math.min(limit, value.length())); }
}
