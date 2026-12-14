package dev.softwarefactory.preflight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.zaxxer.hikari.HikariDataSource;
import dev.softwarefactory.planning.ImplementationPlan;
import dev.softwarefactory.planning.ImplementationPlan.AcceptanceCriterion;
import dev.softwarefactory.planning.ImplementationPlan.ApiOperation;
import dev.softwarefactory.planning.ImplementationPlan.Page;
import dev.softwarefactory.planning.ImplementationPlan.PlannedEntity;
import dev.softwarefactory.planning.ImplementationPlan.PlannedField;
import dev.softwarefactory.planning.ImplementationPlan.SourceRequirement;
import dev.softwarefactory.planning.ImplementationPlan.UnsupportedRequirement;
import dev.softwarefactory.planning.PlannerAgent;
import dev.softwarefactory.planning.PlanValidator;
import dev.softwarefactory.preflight.PreflightReport.Decision;
import dev.softwarefactory.preflight.PreflightReport.EnvironmentCheck;
import dev.softwarefactory.runs.RunContracts.StageDisposition;
import dev.softwarefactory.runs.RunContracts.StageResult;
import dev.softwarefactory.runs.RunWorkspaceService;
import dev.softwarefactory.requirements.RequirementDraft;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

class PreflightStageHandlerTest {
    @TempDir Path temp;

    @Test
    void readyComplexityCandidateIsSavedForPlanningWithoutCreatingProjectWorkspace() throws Exception {
        try (HikariDataSource source = database()) {
            JdbcTemplate db = new JdbcTemplate(source);
            new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(source);
            UUID runId = seed(db, new RequirementDraft("Shelf", "Track a personal reading list", List.of("Reader"),
                    List.of(new RequirementDraft.Entity("Book", List.of(new RequirementDraft.Field("title", "string")))),
                    List.of("Search saved books by title", "Mark a book as read"), List.of("One book list and editor"),
                    "Not required", List.of("Local single-user use"), List.of(), List.of()));
            PlanValidator validator = new PlanValidator();
            RequirementDraft draft = loadDraft(db, runId);
            List<SourceRequirement> sources = validator.sourceRequirements(draft);
            PlannerAgent planner = Mockito.mock(PlannerAgent.class);
            when(planner.createPlan(draft)).thenReturn(plan(draft, sources, List.of(), List.of()));
            PreflightEnvironmentChecker environment = Mockito.mock(PreflightEnvironmentChecker.class);
            when(environment.check()).thenReturn(List.of(new EnvironmentCheck("Maven", "PASS", "Version 3.9 is available.")));
            PreflightStore store = new PreflightStore(db, new com.fasterxml.jackson.databind.ObjectMapper());
            RunWorkspaceService workspaces = new RunWorkspaceService(temp.resolve("projects").toString());
            PreflightStageHandler handler = new PreflightStageHandler(db, new com.fasterxml.jackson.databind.ObjectMapper(), planner,
                    validator, new PreflightCapabilityCatalog(), environment, store);

            StageResult result = handler.execute(runId, workspaces.workspacePathFor(runId), 1, null);

            assertTrue(result.passed());
            assertEquals(Decision.READY.name(), store.report(runId).get("decision"));
            assertTrue(store.candidatePlan(runId).isPresent());
            assertTrue(sources.stream().allMatch(sourceRequirement -> ((List<?>) store.report(runId).get("findings")).stream()
                    .map(finding -> (java.util.Map<?,?>) finding)
                    .anyMatch(finding -> sourceRequirement.id().equals(finding.get("requirementId")))));
            assertTrue(((List<?>) store.report(runId).get("findings")).stream()
                    .map(finding -> (java.util.Map<?,?>) finding)
                    .allMatch(finding -> !((List<?>) finding.get("evidence")).isEmpty()),
                    "A READY decision must show plan or capability evidence for every finding.");
            assertFalse(Files.exists(workspaces.workspacePathFor(runId)), "Pre-flight must not create the run workspace.");
        }
    }

    @Test
    void plannerReportedUnsupportedRequirementBlocksEvenWhenMarkedNonBlocking() throws Exception {
        try (HikariDataSource source = database()) {
            JdbcTemplate db = new JdbcTemplate(source);
            new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(source);
            RequirementDraft draft = new RequirementDraft("Health AI", "Help a clinician review cases", List.of("Clinician"),
                    List.of(new RequirementDraft.Entity("Book", List.of(new RequirementDraft.Field("title", "string")))),
                    List.of("Use a neural network to diagnose all diseases"), List.of("Clinical diagnosis review"), "No login required", List.of(), List.of(), List.of());
            UUID runId = seed(db, draft);
            PlanValidator validator = new PlanValidator();
            List<SourceRequirement> sources = validator.sourceRequirements(draft);
            PlannerAgent planner = Mockito.mock(PlannerAgent.class);
            when(planner.createPlan(draft)).thenReturn(plan(draft, sources,
                    List.of(new UnsupportedRequirement("Neural diagnosis", "Clinical diagnosis is not implemented.", false,
                            List.of("feature:Use a neural network to diagnose all diseases"))), List.of()));
            PreflightEnvironmentChecker environment = Mockito.mock(PreflightEnvironmentChecker.class);
            when(environment.check()).thenReturn(List.of(new EnvironmentCheck("Maven", "PASS", "Version 3.9 is available.")));
            PreflightStore store = new PreflightStore(db, new com.fasterxml.jackson.databind.ObjectMapper());
            RunWorkspaceService workspaces = new RunWorkspaceService(temp.resolve("blocked-projects").toString());
            PreflightStageHandler handler = new PreflightStageHandler(db, new com.fasterxml.jackson.databind.ObjectMapper(), planner,
                    validator, new PreflightCapabilityCatalog(), environment, store);

            StageResult result = handler.execute(runId, workspaces.workspacePathFor(runId), 1, null);

            assertFalse(result.passed());
            assertEquals(StageDisposition.NOT_DELIVERABLE, result.disposition());
            assertEquals(Decision.NOT_DELIVERABLE.name(), store.report(runId).get("decision"));
            assertTrue(((List<?>) store.report(runId).get("blockers")).toString().contains("Clinical diagnosis is not implemented."));
            verify(planner).createPlan(draft);
            assertFalse(Files.exists(workspaces.workspacePathFor(runId)));
        }
    }

    @Test
    void missingRequiredToolFailsClosedWithoutCallingPlanner() throws Exception {
        try (HikariDataSource source = database()) {
            JdbcTemplate db = new JdbcTemplate(source);
            new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(source);
            RequirementDraft draft = new RequirementDraft("Shelf", "Track reading", List.of(), List.of(), List.of("List books"),
                    List.of("One list"), "No login", List.of(), List.of(), List.of());
            UUID runId = seed(db, draft);
            PlanValidator validator = new PlanValidator();
            PlannerAgent planner = Mockito.mock(PlannerAgent.class);
            PreflightEnvironmentChecker environment = Mockito.mock(PreflightEnvironmentChecker.class);
            when(environment.check()).thenReturn(List.of(new EnvironmentCheck("Node.js", "FAIL", "Node.js is unavailable.")));
            PreflightStore store = new PreflightStore(db, new com.fasterxml.jackson.databind.ObjectMapper());
            RunWorkspaceService workspaces = new RunWorkspaceService(temp.resolve("environment-blocked").toString());
            PreflightStageHandler handler = new PreflightStageHandler(db, new com.fasterxml.jackson.databind.ObjectMapper(), planner,
                    validator, new PreflightCapabilityCatalog(), environment, store);

            StageResult result = handler.execute(runId, workspaces.workspacePathFor(runId), 1, null);

            assertEquals(StageDisposition.NOT_DELIVERABLE, result.disposition());
            assertEquals(Decision.NOT_DELIVERABLE.name(), store.report(runId).get("decision"));
            verify(planner, never()).createPlan(draft);
            assertFalse(Files.exists(workspaces.workspacePathFor(runId)));
        }
    }

    @Test
    void blocksKnownUnsupportedComplexitiesWithSpecificReasonsBeforeAskingThePlanner() throws Exception {
        try (HikariDataSource source = database()) {
            JdbcTemplate db = new JdbcTemplate(source);
            new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(source);
            RequirementDraft draft = new RequirementDraft("CareBridge", "Connect patients and clinics", List.of("Patient", "Clinician"),
                    List.of(), List.of("OAuth login with role-based permissions", "Stripe payments and subscriptions",
                            "Twilio video and real-time chat", "Medical file upload to Amazon S3", "SMS and push notifications",
                            "Scheduled appointment reminders", "Multi-tenant clinic data isolation", "Native iOS and Android apps",
                            "Play music and audio playback", "Remote deployment to AWS"),
                    List.of("Clinic booking and consultation"), "OAuth login with role-based permissions",
                    List.of("No external integrations are needed for local test data."), List.of(), List.of());
            UUID runId = seed(db, draft);
            PlannerAgent planner = Mockito.mock(PlannerAgent.class);
            PreflightEnvironmentChecker environment = Mockito.mock(PreflightEnvironmentChecker.class);
            when(environment.check()).thenReturn(List.of(new EnvironmentCheck("Maven", "PASS", "Version 3.9 is available.")));
            PreflightStore store = new PreflightStore(db, new com.fasterxml.jackson.databind.ObjectMapper());
            RunWorkspaceService workspaces = new RunWorkspaceService(temp.resolve("complex-blocked-projects").toString());
            PreflightCapabilityCatalog catalog = new PreflightCapabilityCatalog();
            PreflightStageHandler handler = new PreflightStageHandler(db, new com.fasterxml.jackson.databind.ObjectMapper(), planner,
                    new PlanValidator(), catalog, environment, store);

            StageResult result = handler.execute(runId, workspaces.workspacePathFor(runId), 1, null);

            assertEquals(StageDisposition.NOT_DELIVERABLE, result.disposition());
            assertEquals(Decision.NOT_DELIVERABLE.name(), store.report(runId).get("decision"));
            String blockers = ((List<?>) store.report(runId).get("blockers")).toString().toLowerCase();
            for (String expected : List.of("oauth", "stripe", "twilio", "real-time", "file upload", "amazon s3",
                    "sms", "push", "scheduled", "multi-tenant", "native ios", "audio playback", "remote deployment"))
                assertTrue(blockers.contains(expected), expected);
            List<?> findings = (List<?>) store.report(runId).get("findings");
            assertTrue(findings.stream().map(value -> (java.util.Map<?,?>) value)
                    .anyMatch(value -> "constraint:No external integrations are needed for local test data.".equals(value.get("requirementId"))
                            && !"UNSUPPORTED".equals(value.get("status"))),
                    "Explicitly negated external integrations must not be flagged as requested.");
            verify(planner, never()).createPlan(draft);
            assertFalse(Files.exists(workspaces.workspacePathFor(runId)));
        }
    }

    private ImplementationPlan plan(RequirementDraft draft, List<SourceRequirement> sources,
            List<UnsupportedRequirement> unsupported, List<String> blockers) {
        List<String> ids = sources.stream().map(SourceRequirement::id).toList();
        List<AcceptanceCriterion> criteria = sources.stream().map(source -> new AcceptanceCriterion(
                "AC-" + Math.abs(source.id().hashCode()), "Satisfy " + source.description(), List.of(source.id()))).toList();
        List<PlannedEntity> entities = draft.entities().isEmpty() ? List.of(new PlannedEntity("Book", "Book record",
                List.of(new PlannedField("title", "string", false, List.of("field:Book.title"))), List.of("entity:Book")))
                : draft.entities().stream().map(entity -> new PlannedEntity(entity.name(), entity.name(),
                        entity.fields().stream().map(field -> new PlannedField(field.name(), field.type(), field.optional(),
                                List.of("field:" + entity.name() + "." + field.name()))).toList(), List.of("entity:" + entity.name()))).toList();
        String entity = entities.getFirst().name();
        List<ApiOperation> operations = List.of(
                new ApiOperation(entity, "list", "GET", "/api/books", "List", ids, List.of()),
                new ApiOperation(entity, "create", "POST", "/api/books", "Create", ids, List.of()),
                new ApiOperation(entity, "get", "GET", "/api/books/{identifier}", "Get", ids, List.of()),
                new ApiOperation(entity, "update", "PUT", "/api/books/{identifier}", "Update", ids, List.of()),
                new ApiOperation(entity, "delete", "DELETE", "/api/books/{identifier}", "Delete", ids, List.of()));
        return new ImplementationPlan("1.0", draft.appName(), draft.purpose(), ids, entities, operations,
                List.of(new Page("Books", "Book list", ids, List.of())), criteria, List.of(), unsupported, blockers, List.of());
    }

    private RequirementDraft loadDraft(JdbcTemplate db, UUID runId) {
        String value = db.queryForObject("SELECT draft_json FROM requirement_snapshot WHERE session_id=(SELECT session_id FROM generation_run WHERE id=?)",
                String.class, runId.toString());
        try { return new com.fasterxml.jackson.databind.ObjectMapper().readValue(value, RequirementDraft.class); }
        catch (Exception error) { throw new AssertionError(error); }
    }

    private UUID seed(JdbcTemplate db, RequirementDraft draft) throws Exception {
        UUID sessionId = UUID.randomUUID(), runId = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.now());
        String json = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(draft);
        db.update("INSERT INTO requirement_session(id,status,draft_json,version,created_at,updated_at) VALUES(?,'CONFIRMED',?,1,?,?)",
                sessionId.toString(), json, now, now);
        db.update("INSERT INTO requirement_snapshot(session_id,version,draft_json,confirmed_at) VALUES(?,1,?,?)", sessionId.toString(), json, now);
        db.update("INSERT INTO confirmed_submission(id,session_id,version,created_at) VALUES(?,?,1,?)", UUID.randomUUID().toString(), sessionId.toString(), now);
        db.update("INSERT INTO generation_run(id,session_id,version,workflow_id,status,created_at,updated_at) VALUES(?,?,1,?,'QUEUED',?,?)",
                runId.toString(), sessionId.toString(), "factory-" + runId, now, now);
        return runId;
    }

    private HikariDataSource database() {
        HikariDataSource source = new HikariDataSource();
        source.setJdbcUrl("jdbc:h2:mem:preflight_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        source.setUsername("sa"); source.setPassword("");
        return source;
    }
}
