package dev.softwarefactory.runs;

import dev.softwarefactory.runs.RunContracts.Stage;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RunWriteService {
    private final JdbcTemplate db;
    public RunWriteService(JdbcTemplate db) { this.db = db; }

    @Transactional
    public UUID create(UUID sessionId, int version) {
        UUID runId = UUID.randomUUID();
        Instant now = Instant.now();
        db.update("INSERT INTO generation_run(id,session_id,version,workflow_id,status,created_at,updated_at) VALUES(?,?,?,?,?,?,?)",
                runId.toString(), sessionId.toString(), version, "factory-" + runId, "QUEUED", Timestamp.from(now), Timestamp.from(now));
        for (Stage stage : Stage.values()) {
            db.update("INSERT INTO generation_stage(run_id,stage,attempt,status) VALUES(?,?,1,'PENDING')", runId.toString(), stage.name());
        }
        return runId;
    }

    public void deferLaunch(UUID runId) {
        db.update("UPDATE generation_run SET error_summary='Temporal is unavailable; this run remains queued and will be retried.',updated_at=? WHERE id=? AND status='QUEUED'",
                Timestamp.from(Instant.now()), runId.toString());
    }
}
