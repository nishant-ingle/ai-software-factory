package dev.softwarefactory.preflight;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.planning.ImplementationPlan;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Persists the gate decision outside the generated-project workspace. */
@Component
public class PreflightStore {
    private final JdbcTemplate db;
    private final ObjectMapper json;

    public PreflightStore(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    public void save(UUID runId, int snapshotVersion, PreflightReport report, ImplementationPlan candidatePlan) {
        try {
            String reportJson = json.writerWithDefaultPrettyPrinter().writeValueAsString(report);
            String planJson = candidatePlan == null ? null : json.writerWithDefaultPrettyPrinter().writeValueAsString(candidatePlan);
            db.update("MERGE INTO generation_preflight(run_id,snapshot_version,catalog_version,decision,report_json,candidate_plan_json,assessed_at) KEY(run_id) VALUES(?,?,?,?,?,?,?)",
                    runId.toString(), snapshotVersion, report.capabilityCatalogVersion(), report.decision().name(),
                    reportJson, planJson, Timestamp.from(Instant.parse(report.assessedAt())));
        } catch (Exception error) {
            throw new IllegalStateException("Pre-flight result could not be persisted.", error);
        }
    }

    public Map<String,Object> report(UUID runId) {
        List<String> rows = db.query("SELECT report_json FROM generation_preflight WHERE run_id=?", (rs, row) -> rs.getString(1), runId.toString());
        if (rows.isEmpty()) return Map.of();
        try {
            return json.readValue(rows.getFirst(), new TypeReference<>() {});
        } catch (Exception error) {
            return Map.of("decision", "UNAVAILABLE", "summary", "The pre-flight report could not be read.");
        }
    }

    public Optional<ImplementationPlan> candidatePlan(UUID runId) {
        List<String> rows = db.query("SELECT candidate_plan_json FROM generation_preflight WHERE run_id=? AND decision='READY'",
                (rs, row) -> rs.getString(1), runId.toString());
        if (rows.isEmpty() || rows.getFirst() == null) return Optional.empty();
        try {
            return Optional.of(json.readValue(rows.getFirst(), ImplementationPlan.class));
        } catch (Exception error) {
            throw new IllegalStateException("The approved pre-flight plan could not be read.", error);
        }
    }

    public boolean hasReport(UUID runId) {
        Integer count = db.queryForObject("SELECT COUNT(*) FROM generation_preflight WHERE run_id=?", Integer.class, runId.toString());
        return count != null && count > 0;
    }
}
