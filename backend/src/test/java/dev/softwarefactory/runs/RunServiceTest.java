package dev.softwarefactory.runs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.zaxxer.hikari.HikariDataSource;
import java.nio.file.Path;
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
    void keepsStartFailuresQueuedAndRetriesTheSameRunIdempotently() {
        try (HikariDataSource dataSource = database()) {
            JdbcTemplate db = new JdbcTemplate(dataSource);
            new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(dataSource);
            UUID sessionId = UUID.randomUUID();
            seedConfirmedSnapshot(db, sessionId);
            RunWriteService writes = new RunWriteService(db);
            RunService unavailable = new RunService(db, writes,
                    (workflowId, input) -> { throw new IllegalStateException("Temporal is offline"); }, 2, 2);

            Map<String, Object> first = unavailable.submit(sessionId, 1);
            Map<?, ?> firstRun = (Map<?, ?>) first.get("run");
            assertEquals("QUEUED", firstRun.get("status"));
            assertEquals("Temporal is unavailable; this run remains queued and will be retried.", firstRun.get("error_summary"));
            assertEquals(6, ((java.util.List<?>) first.get("stages")).size());

            AtomicInteger starts = new AtomicInteger();
            RunService recovered = new RunService(db, writes, (workflowId, input) -> starts.incrementAndGet(), 2, 2);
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
