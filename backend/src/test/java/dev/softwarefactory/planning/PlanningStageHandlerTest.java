package dev.softwarefactory.planning;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zaxxer.hikari.HikariDataSource;
import dev.softwarefactory.backend.BackendApiContractWriter;
import dev.softwarefactory.requirements.RequirementDraft;
import dev.softwarefactory.runs.RunContracts.Stage;
import dev.softwarefactory.runs.RunContracts.StageResult;
import dev.softwarefactory.runs.RunWriteService;
import io.temporal.failure.ApplicationFailure;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

class PlanningStageHandlerTest {
    @TempDir Path temporaryDirectory;

    @Test
    void plansFromImmutableConfirmedSnapshotAndWritesSharedRunArtifact() throws Exception {
        RequirementDraft draft = PlanningFixtures.requirements();
        PlanValidator validator = new PlanValidator();
        ImplementationPlan expected = validator.completeSafeTraceabilityGaps(draft, PlanningFixtures.plan(draft));
        ObjectMapper json = new ObjectMapper();
        String modelOutput = json.writeValueAsString(expected);
        try (HikariDataSource dataSource = database()) {
            JdbcTemplate db = new JdbcTemplate(dataSource);
            new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(dataSource);
            UUID runId = seedConfirmedRun(db, json, draft, "changed mutable draft must not be used");
            PlannerAgent planner = agentWithOutput(modelOutput, json);
            PlanningStageHandler handler = new PlanningStageHandler(db, json, planner, validator,
                    new BackendApiContractWriter(json));
            Path workspace = temporaryDirectory.resolve("workspace").resolve(runId.toString());

            StageResult result = handler.execute(runId, workspace, 1, null);

            assertTrue(result.passed());
            Path artifact = workspace.resolve(".factory/plan.json");
            assertTrue(Files.isRegularFile(artifact));
            assertEquals(expected, json.readValue(artifact.toFile(), ImplementationPlan.class));
            assertTrue(Files.isRegularFile(workspace.resolve(".factory/api-contract.json")));
            assertEquals("3.0.3", json.readTree(workspace.resolve(".factory/api-contract.json").toFile()).path("openapi").asText());
        }
    }

    @Test
    void savesUnsupportedBlockersAndFailsPlanStageWithoutPassingItDownstream() throws Exception {
        RequirementDraft draft = new RequirementDraft("Book tracker", "Track books", List.of("Reader"),
                List.of(new RequirementDraft.Entity("Book", List.of(new RequirementDraft.Field("title", "string")))),
                List.of("Send email notifications", "Add a book"), List.of("Library"), "None", List.of(),
                List.of("One reader uses the app"), List.of());
        ImplementationPlan base = PlanningFixtures.plan(draft);
        ImplementationPlan blocked = PlanningFixtures.withUnsupported(base, "Send email notifications", "feature:Send email notifications");
        ObjectMapper json = new ObjectMapper();
        try (HikariDataSource dataSource = database()) {
            JdbcTemplate db = new JdbcTemplate(dataSource);
            new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(dataSource);
            UUID runId = seedConfirmedRun(db, json, draft, "Track books");
            PlanningStageHandler handler = new PlanningStageHandler(db, json,
                    agentWithOutput(json.writeValueAsString(blocked), json), new PlanValidator(), new BackendApiContractWriter(json));
            Path workspace = temporaryDirectory.resolve("blocked").resolve(runId.toString());

            StageResult result = handler.execute(runId, workspace, 1, null);

            assertFalse(result.passed());
            assertTrue(result.summary().contains("1 unsupported requirement"));
            assertTrue(Files.isRegularFile(workspace.resolve(".factory/plan.json")),
                    "the blocker report must survive the failed stage");
        }
    }

    @Test
    void refusesToPlanWhenAConfirmedSnapshotIsMissing() throws Exception {
        ObjectMapper json = new ObjectMapper();
        try (HikariDataSource dataSource = database()) {
            JdbcTemplate db = new JdbcTemplate(dataSource);
            new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(dataSource);
            UUID sessionId = UUID.randomUUID();
            Timestamp now = Timestamp.from(Instant.now());
            db.update("INSERT INTO requirement_session(id,status,draft_json,version,created_at,updated_at) VALUES(?, 'CONFIRMED', '{}', 1, ?, ?)",
                    sessionId.toString(), now, now);
            db.update("INSERT INTO confirmed_submission(id,session_id,version,created_at) VALUES(?,?,1,?)",
                    UUID.randomUUID().toString(), sessionId.toString(), now);
            UUID runId = new RunWriteService(db).create(sessionId, 1);
            PlanningStageHandler handler = new PlanningStageHandler(db, json,
                    agentWithOutput("{}", json), new PlanValidator(), new BackendApiContractWriter(json));

            ApplicationFailure failure = assertThrows(ApplicationFailure.class,
                    () -> handler.execute(runId, temporaryDirectory, 1, null));
            assertEquals("ConfirmedSnapshotMissing", failure.getType());
        }
    }

    private HikariDataSource database() {
        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setJdbcUrl("jdbc:h2:mem:planning_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        dataSource.setUsername("sa");
        dataSource.setPassword("");
        return dataSource;
    }

    private UUID seedConfirmedRun(JdbcTemplate db, ObjectMapper json, RequirementDraft confirmed, String mutableDraft) throws Exception {
        UUID sessionId = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.now());
        db.update("INSERT INTO requirement_session(id,status,draft_json,version,created_at,updated_at) VALUES(?, 'CONFIRMED', ?, 1, ?, ?)",
                sessionId.toString(), json.writeValueAsString(new RequirementDraft("Mutable", mutableDraft, List.of(), List.of(),
                        List.of(), List.of(), "None", List.of(), List.of(), List.of())), now, now);
        db.update("INSERT INTO requirement_snapshot(session_id,version,draft_json,confirmed_at) VALUES(?,1,?,?)",
                sessionId.toString(), json.writeValueAsString(confirmed), now);
        db.update("INSERT INTO confirmed_submission(id,session_id,version,created_at) VALUES(?,?,1,?)",
                UUID.randomUUID().toString(), sessionId.toString(), now);
        return new RunWriteService(db).create(sessionId, 1);
    }

    private PlannerAgent agentWithOutput(String output, ObjectMapper json) throws Exception {
        Path agentsRoot = temporaryDirectory.resolve("agents");
        Path profile = agentsRoot.resolve("planner/AGENTS.md");
        Files.createDirectories(profile.getParent());
        Files.writeString(profile, "planner test profile");
        Path shared = temporaryDirectory.resolve("AGENTS.md");
        Files.writeString(shared, "shared test instructions");
        return new PlannerAgent((system, user) -> output, new PlannerProfileLoader(agentsRoot.toString(), shared.toString()),
                new PlanValidator(), json);
    }
}
