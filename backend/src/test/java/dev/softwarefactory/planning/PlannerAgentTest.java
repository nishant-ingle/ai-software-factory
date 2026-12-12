package dev.softwarefactory.planning;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PlannerAgentTest {
    @TempDir Path temporaryDirectory;

    @Test
    void loadsPlannerProfileAndCallsStubModelWithConfirmedRequirementsAndSourceCatalogue() throws Exception {
        RequirementDraftFixture fixture = fixture();
        AtomicReference<String> capturedSystem = new AtomicReference<>();
        AtomicReference<String> capturedUser = new AtomicReference<>();
        PlanningModel model = (system, user) -> {
            capturedSystem.set(system);
            capturedUser.set(user);
            return fixture.planJson;
        };

        ImplementationPlan result = fixture.agent(model).createPlan(PlanningFixtures.requirements());

        assertEquals("Book tracker", result.appName());
        assertTrue(capturedSystem.get().contains("test profile instructions"));
        assertTrue(capturedSystem.get().contains("test shared instructions"));
        assertTrue(capturedSystem.get().contains("Do not invent entities"));
        assertTrue(capturedUser.get().contains("Track books I have read"));
        assertTrue(capturedUser.get().contains("feature:Add a book"));
    }

    @Test
    void rejectsMalformedPlannerOutputWithSpecificSchemaError() throws Exception {
        RequirementDraftFixture fixture = fixture();
        PlanningModel malformed = (system, user) -> "{\"schemaVersion\":\"1.0\"}";

        PlanningException error = assertThrows(PlanningException.class,
                () -> fixture.agent(malformed).createPlan(PlanningFixtures.requirements()));

        assertTrue(error.getMessage().contains("missing required field"));
        assertTrue(!error.retryable());
    }

    private RequirementDraftFixture fixture() throws Exception {
        Path agentsRoot = temporaryDirectory.resolve("agents");
        Path profile = agentsRoot.resolve("planner/AGENTS.md");
        Files.createDirectories(profile.getParent());
        Files.writeString(profile, "test profile instructions");
        Path shared = temporaryDirectory.resolve("AGENTS.md");
        Files.writeString(shared, "test shared instructions");
        ObjectMapper json = new ObjectMapper();
        String output = json.writeValueAsString(PlanningFixtures.plan(PlanningFixtures.requirements()));
        return new RequirementDraftFixture(agentsRoot, shared, json, output);
    }

    private record RequirementDraftFixture(Path agentsRoot, Path sharedInstructions, ObjectMapper json, String planJson) {
        PlannerAgent agent(PlanningModel model) {
            return new PlannerAgent(model, new PlannerProfileLoader(agentsRoot.toString(), sharedInstructions.toString()), new PlanValidator(), json);
        }
    }
}
