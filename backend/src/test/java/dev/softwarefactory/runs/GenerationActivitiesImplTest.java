package dev.softwarefactory.runs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.zaxxer.hikari.HikariDataSource;
import dev.softwarefactory.runs.RunContracts.Stage;
import dev.softwarefactory.runs.RunContracts.StageResult;
import dev.softwarefactory.runs.RunContracts.StageDisposition;
import dev.softwarefactory.runs.RunContracts.QualityDecision;
import dev.softwarefactory.runs.RunContracts.QualityDecisionResult;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

class GenerationActivitiesImplTest {
    @TempDir Path temporaryDirectory;

    @Test
    void rejectedPreflightDoesNotCreateWorkspaceOrQualityReport() {
        try (HikariDataSource dataSource = database()) {
            new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(dataSource);
            JdbcTemplate db = new JdbcTemplate(dataSource);
            UUID runId = seedQueuedRun(db, UUID.randomUUID());
            RunWorkspaceService workspaces = new RunWorkspaceService(temporaryDirectory.resolve("preflight-projects").toString());
            GenerationStageHandler preflight = new GenerationStageHandler() {
                @Override public Stage stage() { return Stage.PREFLIGHT; }
                @Override public StageResult execute(UUID actualRunId, Path workspace, int attempt, StageResult repairContext) {
                    assertEquals(runId, actualRunId);
                    assertEquals(temporaryDirectory.resolve("preflight-projects").resolve(runId.toString()), workspace);
                    assertFalse(Files.exists(workspace));
                    return new StageResult(false, "Unsupported capability detected.", null, "unsupported",
                            StageDisposition.NOT_DELIVERABLE);
                }
            };
            GenerationActivitiesImpl activities = new GenerationActivitiesImpl(db, workspaces, List.of(preflight));

            activities.startRun(runId);
            activities.startStage(runId, Stage.PREFLIGHT, 1);
            StageResult result = activities.executeStage(runId, Stage.PREFLIGHT, 1, null);
            activities.finishStage(runId, Stage.PREFLIGHT, 1, result);
            activities.markNotDeliverable(runId, result.summary());

            assertEquals("BLOCKED", db.queryForObject("SELECT status FROM generation_stage WHERE run_id=? AND stage='PREFLIGHT' AND attempt=1", String.class, runId.toString()));
            assertEquals("NOT_DELIVERABLE", db.queryForObject("SELECT status FROM generation_run WHERE id=?", String.class, runId.toString()));
            assertEquals("PREFLIGHT", db.queryForObject("SELECT current_stage FROM generation_run WHERE id=?", String.class, runId.toString()));
            assertFalse(Files.exists(workspaces.workspacePathFor(runId)));
            assertTrue(workspaces.existingWorkspaceFor(runId).isEmpty());
        }
    }

    @Test
    void dispatchesOnlyTheRunWorkspaceAndPersistsRedactedStageFailure() throws Exception {
        try (HikariDataSource dataSource = database()) {
            new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(dataSource);
            JdbcTemplate db = new JdbcTemplate(dataSource);
            UUID sessionId = UUID.randomUUID();
            UUID runId = seedQueuedRun(db, sessionId);
            RunWorkspaceService workspaces = new RunWorkspaceService(temporaryDirectory.resolve("projects").toString());
            AtomicReference<Path> usedWorkspace = new AtomicReference<>();
            GenerationStageHandler handler = new GenerationStageHandler() {
                @Override public Stage stage() { return Stage.PLAN; }
                @Override public StageResult execute(UUID actualRunId, Path workspace, int attempt, StageResult repairContext) {
                    assertEquals(runId, actualRunId);
                    usedWorkspace.set(workspace);
                    return new StageResult(false, "api_key=private-value", null, null);
                }
            };
            GenerationActivitiesImpl activities = new GenerationActivitiesImpl(db, workspaces, List.of(handler));

            activities.startRun(runId);
            assertEquals("RUNNING", db.queryForObject("SELECT status FROM generation_run WHERE id=?", String.class, runId.toString()));
            activities.startStage(runId, Stage.PLAN, 1);
            assertEquals("RUNNING", db.queryForObject("SELECT status FROM generation_stage WHERE run_id=? AND stage='PLAN' AND attempt=1", String.class, runId.toString()));
            StageResult result = activities.executeStage(runId, Stage.PLAN, 1, null);
            activities.finishStage(runId, Stage.PLAN, 1, result);
            activities.failRun(runId, Stage.PLAN, result.summary());

            assertEquals(runId.toString(), usedWorkspace.get().getFileName().toString());
            String runError = db.queryForObject("SELECT error_summary FROM generation_run WHERE id=?", String.class, runId.toString());
            String stageError = db.queryForObject("SELECT error_summary FROM generation_stage WHERE run_id=? AND stage='PLAN' AND attempt=1", String.class, runId.toString());
            assertTrue(runError.contains("[redacted]"));
            assertTrue(stageError.contains("[redacted]"));
            assertFalse(runError.contains("private-value"));
            assertFalse(stageError.contains("private-value"));
            assertEquals("FAILED", db.queryForObject("SELECT status FROM generation_run WHERE id=?", String.class, runId.toString()));
            var report = new ObjectMapper().readValue(workspaces.workspaceFor(runId).resolve(QualityReportService.REPORT).toFile(), new TypeReference<java.util.Map<String,Object>>() {});
            assertEquals("FAILED", report.get("status"));
            assertEquals(4, ((List<?>) report.get("checks")).size());
            assertTrue(((List<?>) report.get("checks")).stream().map(c -> (java.util.Map<?,?>) c).allMatch(c -> "NOT_RUN".equals(c.get("status"))));
            assertEquals(4, ((List<?>) report.get("unresolvedFailures")).size());
        }
    }

    @Test
    void persistsTargetedRepairAndItsOutcomeWithoutExposingSecrets() {
        try (HikariDataSource dataSource = database()) {
            new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(dataSource);
            JdbcTemplate db = new JdbcTemplate(dataSource);
            UUID runId = seedQueuedRun(db, UUID.randomUUID());
            GenerationActivitiesImpl activities = new GenerationActivitiesImpl(db,
                    new RunWorkspaceService(temporaryDirectory.resolve("projects").toString()), List.of());
            activities.recordRepair(runId, 1, "BACKEND", "RUNNING", "Book update returns 500", "api_key=secret", null);
            Timestamp started = db.queryForObject("SELECT started_at FROM generation_repair WHERE run_id=? AND repair_number=1", Timestamp.class, runId.toString());
            activities.recordRepair(runId, 1, "BACKEND", "COMPLETED", "Book update returns 500", "api_key=secret", "Backend repaired and compiled.");
            assertEquals("COMPLETED", db.queryForObject("SELECT status FROM generation_repair WHERE run_id=? AND repair_number=1", String.class, runId.toString()));
            assertEquals(started, db.queryForObject("SELECT started_at FROM generation_repair WHERE run_id=? AND repair_number=1", Timestamp.class, runId.toString()));
            String failure = db.queryForObject("SELECT failure_summary FROM generation_repair WHERE run_id=? AND repair_number=1", String.class, runId.toString());
            assertTrue(failure.contains("[redacted]"));
            assertFalse(failure.contains("secret"));
            assertTrue(db.queryForObject("SELECT completed_at FROM generation_repair WHERE run_id=? AND repair_number=1", Timestamp.class, runId.toString()) != null);
            activities.recordQualityDecision(runId, 1, new QualityDecisionResult(QualityDecision.REPAIR_REQUIRED, "BACKEND", "assigned with budget remaining"));
            activities.recordQualityDecision(runId, 2, new QualityDecisionResult(QualityDecision.ACCEPTED, null, "all checks passed"));
            assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM generation_quality_decision WHERE run_id=?", Integer.class, runId.toString()));
            assertEquals("ACCEPTED", db.queryForObject("SELECT decision FROM generation_quality_decision WHERE run_id=? AND quality_attempt=2", String.class, runId.toString()));
        }
    }

    @Test
    void finalSuccessReportAggregatesChecksRepairDecisionAndEvidenceReferences() throws Exception {
        try (HikariDataSource dataSource = database()) {
            new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(dataSource);
            JdbcTemplate db = new JdbcTemplate(dataSource);
            UUID runId = seedQueuedRun(db, UUID.randomUUID());
            RunWorkspaceService workspaces = new RunWorkspaceService(temporaryDirectory.resolve("success-projects").toString());
            Path checks = workspaces.workspaceFor(runId).resolve(".factory/quality-checks.json");
            Files.createDirectories(checks.getParent());
            Files.writeString(checks, """
                    [{"name":"backend","stage":"QUALITY","status":"PASS","command":"mvn -B test","summary":"passed"},
                     {"name":"frontend","stage":"QUALITY","status":"PASS","command":"npm run test:run","summary":"passed"},
                     {"name":"integration","stage":"QUALITY","status":"PASS","command":"CRUD smoke","summary":"passed"},
                     {"name":"generated-app-e2e","stage":"QUALITY","status":"PASS","command":"npm run test:e2e","summary":"browser journeys passed"}]
                    """);
            GenerationActivitiesImpl activities = new GenerationActivitiesImpl(db, workspaces, List.of());
            activities.recordRepair(runId, 1, "BACKEND", "RUNNING", "update criterion", "failed output", null);
            activities.recordRepair(runId, 1, "BACKEND", "COMPLETED", "update criterion", "failed output", "fixed");
            activities.recordQualityDecision(runId, 1, new QualityDecisionResult(QualityDecision.REPAIR_REQUIRED, "BACKEND", "repair available"));
            activities.recordQualityDecision(runId, 2, new QualityDecisionResult(QualityDecision.ACCEPTED, null, "all passed"));
            activities.finishRun(runId);
            var report = new ObjectMapper().readValue(workspaces.workspaceFor(runId).resolve(QualityReportService.REPORT).toFile(), new TypeReference<java.util.Map<String,Object>>() {});
            assertEquals("COMPLETED", report.get("status"));
            assertTrue(String.valueOf(report.get("summary")).contains("All required quality checks passed"));
            assertEquals(4, ((List<?>) report.get("checks")).size());
            assertEquals(1, ((List<?>) report.get("repairs")).size());
            assertEquals(2, ((List<?>) report.get("decisions")).size());
            assertTrue(((List<?>) report.get("unresolvedFailures")).isEmpty());
            assertTrue(((List<?>) report.get("checks")).stream().map(c -> (java.util.Map<?,?>) c)
                    .allMatch(c -> String.valueOf(c.get("evidenceReference")).contains("quality-checks.json")));
        }
    }

    @Test
    void persistsFailedRunStatusEvenWhenQualityReportCannotBeWritten() {
        try (HikariDataSource dataSource = database()) {
            new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(dataSource);
            JdbcTemplate db = new JdbcTemplate(dataSource);
            UUID runId = seedQueuedRun(db, UUID.randomUUID());
            RunWorkspaceService workspaces = new RunWorkspaceService(temporaryDirectory.resolve("projects").toString());
            GenerationActivitiesImpl activities = new GenerationActivitiesImpl(db, workspaces, List.of());
            // A regular file at the workspace path prevents report creation.
            Path workspace = workspaces.workspaceFor(runId);
            try {
                Files.delete(workspace);
                Files.writeString(workspace, "not a directory");
            } catch (Exception error) {
                throw new AssertionError(error);
            }

            org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class,
                    () -> activities.failRun(runId, Stage.QUALITY, "quality report unavailable"));
            assertEquals("FAILED", db.queryForObject("SELECT status FROM generation_run WHERE id=?", String.class, runId.toString()));
            assertEquals("QUALITY", db.queryForObject("SELECT current_stage FROM generation_run WHERE id=?", String.class, runId.toString()));
            assertEquals("quality report unavailable", db.queryForObject("SELECT error_summary FROM generation_run WHERE id=?", String.class, runId.toString()));
        }
    }

    private HikariDataSource database() {
        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setJdbcUrl("jdbc:h2:mem:activity_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        dataSource.setUsername("sa");
        dataSource.setPassword("");
        return dataSource;
    }

    private UUID seedQueuedRun(JdbcTemplate db, UUID sessionId) {
        Timestamp now = Timestamp.from(Instant.now());
        db.update("INSERT INTO requirement_session(id,status,draft_json,version,created_at,updated_at) VALUES(?, 'CONFIRMED', '{}', 1, ?, ?)",
                sessionId.toString(), now, now);
        db.update("INSERT INTO requirement_snapshot(session_id,version,draft_json,confirmed_at) VALUES(?,1,'{}',?)",
                sessionId.toString(), now);
        db.update("INSERT INTO confirmed_submission(id,session_id,version,created_at) VALUES(?,?,1,?)",
                UUID.randomUUID().toString(), sessionId.toString(), now);
        new RunWriteService(db).create(sessionId, 1);
        return UUID.fromString(db.queryForObject("SELECT id FROM generation_run WHERE session_id=?", String.class, sessionId.toString()));
    }
}
