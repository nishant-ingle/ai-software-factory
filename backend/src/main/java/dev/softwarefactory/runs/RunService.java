package dev.softwarefactory.runs;

import dev.softwarefactory.runs.RunContracts.WorkflowInput;
import dev.softwarefactory.preflight.PreflightStore;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class RunService {
    private final JdbcTemplate db;
    private final RunWriteService writes;
    private final GenerationWorkflowStarter starter;
    private final RunWorkspaceService workspaces;
    private final ObjectMapper json;
    private final PreflightStore preflights;
    private final int activityMaxAttempts, maxRepairs;

    public RunService(JdbcTemplate db, RunWriteService writes, GenerationWorkflowStarter starter,
            @Value("${factory.temporal.activity-max-attempts:2}") int activityMaxAttempts,
            @Value("${factory.temporal.max-repairs:2}") int maxRepairs) {
        this(db, writes, starter, new RunWorkspaceService("../output-projects"), new ObjectMapper(), activityMaxAttempts, maxRepairs);
    }

    @Autowired
    public RunService(JdbcTemplate db, RunWriteService writes, GenerationWorkflowStarter starter, RunWorkspaceService workspaces, ObjectMapper json,
            @Value("${factory.temporal.activity-max-attempts:2}") int activityMaxAttempts,
            @Value("${factory.temporal.max-repairs:2}") int maxRepairs) {
        this.db=db; this.writes=writes; this.starter=starter; this.workspaces=workspaces; this.json=json;
        this.preflights = new PreflightStore(db, json);
        this.activityMaxAttempts=activityMaxAttempts; this.maxRepairs=maxRepairs;
    }

    public Map<String,Object> submit(UUID sessionId, int version) {
        Map<String,Object> source = db.queryForList("SELECT s.status AS \"status\",cs.id AS \"submission_id\" FROM requirement_session s JOIN confirmed_submission cs ON cs.session_id=s.id AND cs.version=? JOIN requirement_snapshot snap ON snap.session_id=cs.session_id AND snap.version=cs.version WHERE s.id=? AND s.status='CONFIRMED'",
                version, sessionId.toString()).stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                "A confirmed requirements snapshot is required before creating a run."));
        List<Map<String,Object>> existing = db.queryForList("SELECT id AS \"id\",workflow_id AS \"workflow_id\",status AS \"status\" FROM generation_run WHERE session_id=? AND version=?",
                sessionId.toString(), version);
        UUID runId;
        String workflowId;
        if (existing.isEmpty()) {
            try {
                runId = writes.create(sessionId, version);
                workflowId = "factory-" + runId;
                existing = List.of(Map.of("id", runId.toString(), "workflow_id", workflowId, "status", "QUEUED"));
            } catch (DuplicateKeyException duplicate) {
                Map<String,Object> row = db.queryForMap("SELECT id AS \"id\",workflow_id AS \"workflow_id\",status AS \"status\" FROM generation_run WHERE session_id=? AND version=?", sessionId.toString(), version);
                runId = UUID.fromString((String) row.get("id")); workflowId = (String) row.get("workflow_id");
                existing = List.of(row);
            }
        } else {
            runId = UUID.fromString((String) existing.get(0).get("id")); workflowId = (String) existing.get(0).get("workflow_id");
        }
        String status = String.valueOf(existing.get(0).get("status"));
        if (!terminal(status)) {
            try {
                starter.start(workflowId, new WorkflowInput(runId, sessionId, version, activityMaxAttempts, maxRepairs));
            } catch (RuntimeException error) {
                writes.deferLaunch(runId);
            }
        }
        return get(runId);
    }

    public void reconcileConfirmedSubmissions() {
        List<Map<String,Object>> queued = db.queryForList("SELECT submission.session_id AS \"session_id\",submission.version AS \"version\" FROM confirmed_submission submission LEFT JOIN generation_run run ON run.session_id=submission.session_id AND run.version=submission.version WHERE run.id IS NULL OR run.status='QUEUED'");
        for (Map<String,Object> run : queued) {
            try { submit(UUID.fromString((String) run.get("session_id")), ((Number) run.get("version")).intValue()); }
            catch (RuntimeException ignored) { /* persisted run status and Temporal history remain queryable */ }
        }
    }

    public Map<String,Object> get(UUID id) {
        List<Map<String,Object>> rows = db.queryForList("SELECT id AS \"id\",session_id AS \"session_id\",version AS \"version\",workflow_id AS \"workflow_id\",status AS \"status\",current_stage AS \"current_stage\",error_summary AS \"error_summary\",created_at AS \"created_at\",updated_at AS \"updated_at\" FROM generation_run WHERE id=?", id.toString());
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Generation run not found.");
        List<Map<String,Object>> stages = db.queryForList("SELECT stage AS \"stage\",attempt AS \"attempt\",status AS \"status\",started_at AS \"started_at\",completed_at AS \"completed_at\",error_summary AS \"error_summary\" FROM generation_stage WHERE run_id=? ORDER BY CASE stage WHEN 'PREFLIGHT' THEN 0 WHEN 'PLAN' THEN 1 WHEN 'TEST_AUTHORING' THEN 2 WHEN 'WORKSPACE_SETUP' THEN 3 WHEN 'BACKEND' THEN 4 WHEN 'FRONTEND' THEN 5 WHEN 'QUALITY' THEN 6 END,attempt", id.toString());
        List<Map<String,Object>> repairs = db.queryForList("SELECT repair_number AS \"repairNumber\",owner AS \"owner\",status AS \"status\",failed_criterion AS \"failedCriterion\",failure_summary AS \"failureSummary\",outcome_summary AS \"outcomeSummary\",started_at AS \"startedAt\",completed_at AS \"completedAt\" FROM generation_repair WHERE run_id=? ORDER BY repair_number", id.toString());
        List<Map<String,Object>> decisions = db.queryForList("SELECT quality_attempt AS \"qualityAttempt\",decision AS \"decision\",owner AS \"owner\",reason AS \"reason\",evaluated_at AS \"evaluatedAt\" FROM generation_quality_decision WHERE run_id=? ORDER BY quality_attempt", id.toString());
        return Map.of("run", rows.get(0), "stages", stages, "repairs", repairs, "qualityDecisions", decisions,
                "qualityChecks", qualityChecks(id), "qualityReport", qualityReport(id), "preflightReport", preflights.report(id));
    }

    private List<Map<String,Object>> qualityChecks(UUID id) {
        try {
            Path root = workspaces.existingWorkspaceFor(id).orElse(null);
            if (root == null) return List.of();
            Path report = root.resolve(".factory/quality-checks.json").normalize();
            if (!report.startsWith(root) || Files.isSymbolicLink(root.resolve(".factory")) || Files.isSymbolicLink(report) || !Files.isRegularFile(report)) return List.of();
            List<Map<String,Object>> checks = json.readValue(report.toFile(), new TypeReference<>() {});
            Path evidence = root.resolve(".factory/app-e2e-results").normalize();
            boolean hasBrowserEvidence = evidence.startsWith(root) && !Files.isSymbolicLink(evidence) && Files.isDirectory(evidence)
                    && hasRegularEvidence(evidence);
            if (hasBrowserEvidence) {
                for (int i = 0; i < checks.size(); i++) {
                    Map<String,Object> check = checks.get(i);
                    if ("generated-app-e2e".equals(check.get("name"))) {
                        Map<String,Object> withLink = new java.util.LinkedHashMap<>(check);
                        withLink.put("evidenceUrl", "/api/runs/" + id + "/app-e2e-results.zip");
                        checks.set(i, withLink);
                    }
                }
            }
            return checks;
        } catch (Exception ignored) {
            return List.of();
        }
    }

    private boolean hasRegularEvidence(Path directory) throws java.io.IOException {
        try (var files = Files.walk(directory)) {
            return files.anyMatch(path -> !path.equals(directory) && !Files.isSymbolicLink(path) && Files.isRegularFile(path));
        }
    }

    private Map<String,Object> qualityReport(UUID id) {
        try {
            Path root = workspaces.existingWorkspaceFor(id).orElse(null);
            if (root == null) return Map.of();
            Path report = root.resolve(QualityReportService.REPORT).normalize();
            if (!report.startsWith(root) || Files.isSymbolicLink(root.resolve(".factory")) || Files.isSymbolicLink(report) || !Files.isRegularFile(report)) return Map.of();
            return json.readValue(report.toFile(), new TypeReference<>() {});
        } catch (Exception ignored) { return Map.of(); }
    }

    private boolean terminal(String status) {
        return "COMPLETED".equals(status) || "FAILED".equals(status) || "NOT_DELIVERABLE".equals(status);
    }
}
