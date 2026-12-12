package dev.softwarefactory.testing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.agents.AgentProfileLoader;
import dev.softwarefactory.planning.ImplementationPlan;
import dev.softwarefactory.testing.TestAuthoringManifest.AuthoredTest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TestAuthoringAgentTest {
    @TempDir Path temp;

    @Test
    void loadsSharedAndTesterInstructionsAndReturnsTraceableTestArtifacts() throws Exception {
        AtomicReference<String> system = new AtomicReference<>();
        AtomicReference<String> user = new AtomicReference<>();
        TestAuthoringManifest expected = TestAuthoringFixtures.manifest();
        TestAuthoringAgent agent = agent((s, u) -> {
            system.set(s);
            user.set(u);
            return write(expected);
        });

        TestAuthoringManifest result = agent.author(TestAuthoringFixtures.plan());

        assertEquals(expected, result);
        assertTrue(system.get().contains("shared factory rules"));
        assertTrue(system.get().contains("tester role rules"));
        assertTrue(system.get().contains("expected to be RED"));
        assertTrue(user.get().contains("/api/books"));
        assertTrue(user.get().contains("AC-1"));
    }

    @Test
    void rejectsCriteriaWithoutAutomatedCoverageOrManualReason() throws Exception {
        TestAuthoringManifest incomplete = new TestAuthoringManifest("1.0", "1.0", List.of(),
                TestAuthoringFixtures.manifest().tests());
        TestAuthoringAgent agent = agent((system, user) -> write(incomplete));

        TestAuthoringException error = assertThrows(TestAuthoringException.class,
                () -> agent.author(TestAuthoringFixtures.plan()));

        assertTrue(error.getMessage().contains("account for every plan criterion"));
        assertTrue(!error.retryable());
    }

    @Test
    void acceptsExplicitManualCriteriaAndRejectsAnEmptyManualReason() throws Exception {
        ImplementationPlan basePlan = TestAuthoringFixtures.plan();
        ImplementationPlan plan = new ImplementationPlan(basePlan.schemaVersion(), basePlan.appName(), basePlan.purpose(),
                basePlan.sourceRequirementIds(), basePlan.entities(), basePlan.apiOperations(), basePlan.pages(),
                List.of(basePlan.acceptanceCriteria().getFirst(),
                        new ImplementationPlan.AcceptanceCriterion("AC-2", "A visual animation is smooth", List.of())),
                basePlan.assumptions(), basePlan.unsupportedRequirements(), basePlan.blockers(), basePlan.dependencies());
        TestAuthoringManifest base = TestAuthoringFixtures.manifest();
        TestAuthoringManifest withManual = new TestAuthoringManifest("1.0", "1.0",
                List.of(new TestAuthoringManifest.CriterionDisposition("AC-1", "AUTOMATED", ""),
                        new TestAuthoringManifest.CriterionDisposition("AC-2", "MANUAL", "Requires human visual judgment.")),
                base.tests());
        assertEquals(withManual, agent((s, u) -> write(withManual)).author(plan));

        TestAuthoringManifest noReason = new TestAuthoringManifest("1.0", "1.0",
                List.of(new TestAuthoringManifest.CriterionDisposition("AC-1", "AUTOMATED", ""),
                        new TestAuthoringManifest.CriterionDisposition("AC-2", "MANUAL", "")), base.tests());
        assertTrue(assertThrows(TestAuthoringException.class, () -> agent((s, u) -> write(noReason)).author(plan))
                .getMessage().contains("needs a reason"));
    }

    @Test
    void classifiesTemporaryModelErrorsAsRetryable() throws Exception {
        TestAuthoringAgent agent = agent((system, user) -> {
            throw new dev.softwarefactory.planning.PlanningException("temporary provider outage", true);
        });
        TestAuthoringException error = assertThrows(TestAuthoringException.class,
                () -> agent.author(TestAuthoringFixtures.plan()));
        assertEquals("temporary provider outage", error.getMessage());
        assertTrue(error.retryable());
    }

    @Test
    void rejectsPathTraversalAndApiOperationsOutsideTheContract() throws Exception {
        TestAuthoringManifest valid = TestAuthoringFixtures.manifest();
        AuthoredTest original = valid.tests().getFirst();
        AuthoredTest escaped = new AuthoredTest("backend/src/test/java/../../../../outside.java", original.kind(),
                original.criterionIds(), original.pageNames(), original.apiChecks(), original.expectedInitialStatus(), original.contents());
        TestAuthoringManifest badPath = replace(valid, 0, escaped);
        assertTrue(assertThrows(TestAuthoringException.class, () -> agent((s, u) -> write(badPath))
                .author(TestAuthoringFixtures.plan())).getMessage().contains("safe workspace-relative"));

        AuthoredTest wrongContract = new AuthoredTest(original.path(), original.kind(), original.criterionIds(), original.pageNames(),
                List.of(new TestAuthoringManifest.ApiCheck("DELETE", "/api/admin")), original.expectedInitialStatus(),
                original.contents().replace("/api/books", "/api/admin"));
        TestAuthoringManifest badApi = replace(valid, 0, wrongContract);
        assertTrue(assertThrows(TestAuthoringException.class, () -> agent((s, u) -> write(badApi))
                .author(TestAuthoringFixtures.plan())).getMessage().contains("outside the validated contract"));
    }

    @Test
    void requiresBackendFrontendPageAndEndToEndCoverageForThePlan() throws Exception {
        TestAuthoringManifest valid = TestAuthoringFixtures.manifest();
        TestAuthoringManifest noFrontendApi = replace(valid, 1, new AuthoredTest("frontend/src/books.api.test.jsx",
                "FRONTEND_COMPONENT", List.of("AC-1"), List.of("Library"), List.of(), "RED", "it('test',()=>{});"));
        assertTrue(assertThrows(TestAuthoringException.class, () -> agent((s, u) -> write(noFrontendApi))
                .author(TestAuthoringFixtures.plan())).getMessage().contains("no frontend API test"));

        TestAuthoringManifest noEndToEnd = new TestAuthoringManifest("1.0", "1.0", valid.criteria(),
                valid.tests().stream().filter(test -> !"E2E".equals(test.kind())).toList());
        assertTrue(assertThrows(TestAuthoringException.class, () -> agent((s, u) -> write(noEndToEnd))
                .author(TestAuthoringFixtures.plan())).getMessage().contains("end-to-end test scenario"));
    }

    private TestAuthoringAgent agent(dev.softwarefactory.agents.AgentModel model) throws Exception {
        Path root = temp.resolve("agents");
        Files.createDirectories(root.resolve("tester"));
        Files.writeString(root.resolve("tester/AGENTS.md"), "tester role rules");
        Path shared = temp.resolve("AGENTS.md");
        Files.writeString(shared, "shared factory rules");
        return new TestAuthoringAgent(model, new AgentProfileLoader(root.toString(), shared.toString()), new ObjectMapper());
    }

    private String write(TestAuthoringManifest manifest) {
        try { return new ObjectMapper().writeValueAsString(manifest); }
        catch (Exception error) { throw new RuntimeException(error); }
    }

    private TestAuthoringManifest replace(TestAuthoringManifest manifest, int index, AuthoredTest replacement) {
        var tests = new java.util.ArrayList<>(manifest.tests());
        tests.set(index, replacement);
        return new TestAuthoringManifest(manifest.schemaVersion(), manifest.planSchemaVersion(), manifest.criteria(), tests);
    }
}
