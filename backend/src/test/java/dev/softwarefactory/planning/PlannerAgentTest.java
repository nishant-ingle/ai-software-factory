package dev.softwarefactory.planning;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.requirements.RequirementDraft;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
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
        assertTrue(capturedSystem.get().contains("Do not infer unrelated data or features"));
        assertTrue(capturedSystem.get().contains("preserve every exact option name"));
        assertTrue(capturedSystem.get().contains("For a confirmed one-page read-only catalog search or selector"));
        assertTrue(capturedSystem.get().contains("Do not add POST, item GET, PUT, or DELETE routes"));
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

    @Test
    void fillsMissingCriterionForConfirmedScreenWhenPlannerMappedItToPage() throws Exception {
        RequirementDraftFixture fixture = fixture();
        RequirementDraft requirements = PlanningFixtures.requirements();
        ImplementationPlan valid = PlanningFixtures.plan(requirements);
        String screenSource = "screen:" + requirements.screens().getFirst();
        var criteriaWithoutScreen = valid.acceptanceCriteria().stream()
                .map(criterion -> new ImplementationPlan.AcceptanceCriterion(criterion.id(), criterion.description(),
                        criterion.sourceRequirementIds().stream().filter(source -> !source.equals(screenSource)).toList()))
                .toList();
        var pagesWithoutCriterionLinks = valid.pages().stream()
                .map(page -> page.sourceRequirementIds().contains(screenSource)
                        ? new ImplementationPlan.Page(page.name(), page.description(), page.sourceRequirementIds(), java.util.List.of())
                        : page)
                .toList();
        var operationsWithMissingSource = valid.apiOperations().stream().map(operation ->
                new ImplementationPlan.ApiOperation(operation.entity(), operation.operation(), operation.method(), operation.path(),
                        operation.description(), java.util.List.of(), operation.acceptanceCriterionIds())).toList();
        ImplementationPlan incompleteTrace = new ImplementationPlan(valid.schemaVersion(), valid.appName(), valid.purpose(),
                valid.sourceRequirementIds(), valid.entities(), operationsWithMissingSource, pagesWithoutCriterionLinks, criteriaWithoutScreen,
                valid.assumptions(), valid.unsupportedRequirements(), valid.blockers(), valid.dependencies());
        String output = fixture.json.writeValueAsString(incompleteTrace);
        AtomicInteger calls = new AtomicInteger();

        ImplementationPlan result = fixture.agent((system, user) -> {
            calls.incrementAndGet();
            return output;
        }).createPlan(requirements);

        assertEquals(1, calls.get(), "A valid source-derived criterion should avoid a failing repair call.");
        var generated = result.acceptanceCriteria().stream()
                .filter(criterion -> criterion.sourceRequirementIds().contains(screenSource)).findFirst().orElseThrow();
        assertTrue(generated.description().contains(requirements.screens().getFirst()));
        assertTrue(result.pages().stream().filter(page -> page.sourceRequirementIds().contains(screenSource))
                .allMatch(page -> page.acceptanceCriterionIds().contains(generated.id())));
        assertTrue(result.apiOperations().stream().allMatch(operation -> operation.sourceRequirementIds()
                .contains("entity:" + operation.entity())));
    }

    @Test
    void dropsUnreferencedOptionalDependenciesInsteadOfFailingThePlan() throws Exception {
        RequirementDraftFixture fixture = fixture();
        RequirementDraft requirements = PlanningFixtures.requirements();
        ImplementationPlan base = PlanningFixtures.plan(requirements);
        ImplementationPlan withUnreferencedDependency = new ImplementationPlan(base.schemaVersion(), base.appName(), base.purpose(),
                base.sourceRequirementIds(), base.entities(), base.apiOperations(), base.pages(), base.acceptanceCriteria(),
                base.assumptions(), base.unsupportedRequirements(), base.blockers(),
                java.util.List.of(new ImplementationPlan.PlanDependency("Use the default local database", java.util.List.of())));
        String output = fixture.json.writeValueAsString(withUnreferencedDependency);
        AtomicInteger calls = new AtomicInteger();

        ImplementationPlan result = fixture.agent((system, user) -> {
            calls.incrementAndGet();
            return output;
        }).createPlan(requirements);

        assertTrue(result.dependencies().isEmpty());
        assertEquals(1, calls.get(), "Unreferenced optional metadata should not trigger a model correction call.");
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
