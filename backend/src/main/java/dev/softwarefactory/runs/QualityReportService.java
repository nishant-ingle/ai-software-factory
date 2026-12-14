package dev.softwarefactory.runs;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Builds the terminal quality report from check evidence and durable workflow history. */
@Component
public class QualityReportService {
    static final String REPORT = ".factory/quality-report.json";
    private static final String CHECKS = ".factory/quality-checks.json";
    private static final List<String> REQUIRED_CHECKS = List.of("backend", "frontend", "integration", "generated-app-e2e");
    private final JdbcTemplate db;
    private final RunWorkspaceService workspaces;
    private final ObjectMapper json;

    public QualityReportService(JdbcTemplate db, RunWorkspaceService workspaces, ObjectMapper json) {
        this.db=db; this.workspaces=workspaces; this.json=json;
    }

    public Map<String,Object> generate(UUID runId, String terminalStatus, String terminalError) {
        Path root = workspaces.workspaceFor(runId);
        Path factory = root.resolve(".factory").normalize();
        if (!factory.startsWith(root) || Files.isSymbolicLink(factory)) throw new IllegalStateException("Quality report directory is unsafe.");
        try {
            Files.createDirectories(factory);
            List<Map<String,Object>> checks = readChecks(root);
            List<Map<String,Object>> repairs = db.queryForList("SELECT repair_number AS \"repairNumber\",owner AS \"owner\",status AS \"status\",failed_criterion AS \"failedCriterion\",failure_summary AS \"failureSummary\",outcome_summary AS \"outcomeSummary\",started_at AS \"startedAt\",completed_at AS \"completedAt\" FROM generation_repair WHERE run_id=? ORDER BY repair_number", runId.toString());
            List<Map<String,Object>> decisions = db.queryForList("SELECT quality_attempt AS \"qualityAttempt\",decision AS \"decision\",owner AS \"owner\",reason AS \"reason\",evaluated_at AS \"evaluatedAt\" FROM generation_quality_decision WHERE run_id=? ORDER BY quality_attempt", runId.toString());
            List<Map<String,Object>> unresolved = new ArrayList<>();
            for (Map<String,Object> check : checks) {
                if (!"PASS".equals(check.get("status"))) {
                    unresolved.add(Map.of("check", check.get("name"), "status", check.get("status"),
                            "summary", String.valueOf(check.getOrDefault("summary", "Check did not pass.")),
                            "evidenceReference", check.get("evidenceReference")));
                }
            }
            String summary;
            if ("COMPLETED".equals(terminalStatus) && unresolved.isEmpty()) summary = "All required quality checks passed; the generated project was accepted.";
            else if (!unresolved.isEmpty()) summary = unresolved.size() + " required quality check(s) remain unresolved.";
            else summary = terminalError == null || terminalError.isBlank() ? "Generation failed before quality checks completed." : terminalError;
            if (unresolved.isEmpty() && "FAILED".equals(terminalStatus)) unresolved.add(Map.of("check", "generation", "status", "FAIL",
                    "summary", summary, "evidenceReference", "generation_run.error_summary"));
            Map<String,Object> report = new LinkedHashMap<>();
            report.put("schemaVersion", "1.0"); report.put("runId", runId.toString()); report.put("status", terminalStatus);
            report.put("summary", summary); report.put("checks", checks); report.put("repairs", repairs);
            report.put("decisions", decisions); report.put("unresolvedFailures", unresolved); report.put("generatedAt", Instant.now().toString());
            Path target = factory.resolve("quality-report.json");
            Path temporary = Files.createTempFile(factory, ".quality-report-", ".tmp");
            try {
                json.writerWithDefaultPrettyPrinter().writeValue(temporary.toFile(), report);
                try { Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
                catch (java.nio.file.AtomicMoveNotSupportedException unsupported) { Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING); }
            } finally { Files.deleteIfExists(temporary); }
            return report;
        } catch (IOException error) {
            throw new IllegalStateException("Final quality report could not be persisted for run " + runId + ".", error);
        }
    }

    private List<Map<String,Object>> readChecks(Path root) throws IOException {
        Path path = root.resolve(CHECKS).normalize();
        List<Map<String,Object>> raw = new ArrayList<>();
        if (path.startsWith(root) && !Files.isSymbolicLink(path) && Files.isRegularFile(path))
            raw.addAll(json.readValue(path.toFile(), new TypeReference<>() {}));
        List<Map<String,Object>> checks = new ArrayList<>();
        for (String required : REQUIRED_CHECKS) {
            int index = -1;
            for (int i=0; i<raw.size(); i++) if (required.equals(raw.get(i).get("name"))) { index=i; break; }
            if (index < 0) {
                Map<String,Object> missing = new LinkedHashMap<>();
                missing.put("name", required); missing.put("stage", "QUALITY"); missing.put("status", "NOT_RUN");
                missing.put("summary", "Quality check was not run before this workflow ended.");
                missing.put("evidenceReference", REPORT + "#/checks/" + checks.size()); checks.add(missing);
            } else {
                Map<String,Object> check = new LinkedHashMap<>(raw.get(index));
                check.put("evidenceReference", CHECKS + "/" + index); checks.add(check);
            }
        }
        return checks;
    }
}
