package dev.softwarefactory.runs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.zaxxer.hikari.HikariDataSource;
import java.nio.file.Path;
import java.nio.file.Files;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

class RunServiceTest {
    @TempDir Path temporaryDirectory;

    @Test
    void keepsStartFailuresQueuedAndRetriesTheSameRunIdempotently() throws Exception {
        try (HikariDataSource dataSource = database()) {
            JdbcTemplate db = new JdbcTemplate(dataSource);
            new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(dataSource);
            UUID sessionId = UUID.randomUUID();
            seedConfirmedSnapshot(db, sessionId);
            RunWriteService writes = new RunWriteService(db);
            RunWorkspaceService workspaceService = new RunWorkspaceService(temporaryDirectory.resolve("workspaces").toString());
            RunService unavailable = new RunService(db, writes,
                    (workflowId, input) -> { throw new IllegalStateException("Temporal is offline"); }, workspaceService, new com.fasterxml.jackson.databind.ObjectMapper(), 2, 2);

            Map<String, Object> first = unavailable.submit(sessionId, 1);
            Map<?, ?> firstRun = (Map<?, ?>) first.get("run");
            assertEquals("QUEUED", firstRun.get("status"));
            assertEquals("Temporal is unavailable; this run remains queued and will be retried.", firstRun.get("error_summary"));
            assertEquals(7, ((java.util.List<?>) first.get("stages")).size());
            assertEquals(java.util.List.of(), first.get("qualityChecks"), "not-yet-written evidence must not appear as passed checks");
            UUID runId = UUID.fromString((String) firstRun.get("id"));
            assertEquals(java.util.Optional.empty(), workspaceService.existingWorkspaceFor(runId),
                    "Status reads must not create the workspace before E3B-S1 runs.");
            Path evidence = workspaceService.workspaceFor(runId).resolve(".factory/quality-checks.json");
            Files.createDirectories(evidence.getParent());
            Files.writeString(evidence, "[{\"name\":\"backend\",\"status\":\"FAIL\",\"stage\":\"QUALITY\",\"command\":\"mvn -B test\",\"log\":\"failure\"},{\"name\":\"generated-app-e2e\",\"status\":\"FAIL\",\"stage\":\"QUALITY\",\"summary\":\"Browser journey failed.\"}]");
            Path browserEvidence = workspaceService.workspaceFor(runId).resolve(".factory/app-e2e-results/report.json");
            Files.createDirectories(browserEvidence.getParent()); Files.writeString(browserEvidence,"{}");
            java.util.List<?> attached = (java.util.List<?>) unavailable.get(UUID.fromString((String) firstRun.get("id"))).get("qualityChecks");
            assertEquals("FAIL", ((Map<?, ?>) attached.get(0)).get("status"));
            assertEquals("/api/runs/" + runId + "/app-e2e-results.zip", ((Map<?, ?>) attached.get(1)).get("evidenceUrl"));
            Path finalReport = workspaceService.workspaceFor(UUID.fromString((String) firstRun.get("id"))).resolve(".factory/quality-report.json");
            Files.createDirectories(finalReport.getParent());
            Files.writeString(finalReport, "{\"status\":\"FAILED\",\"summary\":\"One failed check\",\"checks\":[],\"unresolvedFailures\":[]}");
            Map<?, ?> exposedReport = (Map<?, ?>) unavailable.get(UUID.fromString((String) firstRun.get("id"))).get("qualityReport");
            assertEquals("One failed check", exposedReport.get("summary"));

            AtomicInteger starts = new AtomicInteger();
            RunService recovered = new RunService(db, writes, (workflowId, input) -> starts.incrementAndGet(), workspaceService, new com.fasterxml.jackson.databind.ObjectMapper(), 2, 2);
            Map<?, ?> retriedRun = (Map<?, ?>) recovered.submit(sessionId, 1).get("run");
            assertEquals(firstRun.get("id"), retriedRun.get("id"));
            assertEquals(1, starts.get());
            assertNotNull(retriedRun.get("workflow_id"));
        }
    }

    private HikariDataSource database() {
        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setJdbcUrl("jdbc:h2:file:" + temporaryDirectory.resolve("runs").toAbsolutePath());
        dataSource.setUsername("sa");
        dataSource.setPassword("");
        return dataSource;
    }

    private void seedConfirmedSnapshot(JdbcTemplate db, UUID sessionId) {
        Timestamp now = Timestamp.from(Instant.now());
        db.update("INSERT INTO requirement_session(id,status,draft_json,version,created_at,updated_at) VALUES(?, 'CONFIRMED', '{}', 1, ?, ?)",
                sessionId.toString(), now, now);
        db.update("INSERT INTO requirement_snapshot(session_id,version,draft_json,confirmed_at) VALUES(?,1,'{}',?)",
                sessionId.toString(), now);
        db.update("INSERT INTO confirmed_submission(id,session_id,version,created_at) VALUES(?,?,1,?)",
                UUID.randomUUID().toString(), sessionId.toString(), now);
    }
}
