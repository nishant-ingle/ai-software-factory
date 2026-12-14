package dev.softwarefactory.testing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.agents.AgentProfileLoader;
import dev.softwarefactory.planning.ImplementationPlan;
import dev.softwarefactory.testing.TestAuthoringManifest.AuthoredTest;
import dev.softwarefactory.testing.TestAuthoringManifest.CriterionDisposition;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TestAuthoringAgentTest {
    @TempDir Path temp;

    @Test
    void replacesModelInventedSelectorTestHooksWithTheRealAnimatedSelectorContract() throws Exception {
        ImplementationPlan plan = new ImplementationPlan("1.0", "Critter Parade", "A playful figure selector",
                List.of(), List.of(new ImplementationPlan.PlannedEntity("SupportedFigure", "A supported figure",
                        List.of(new ImplementationPlan.PlannedField("name", "string", List.of())), List.of())),
                List.of(new ImplementationPlan.ApiOperation("SupportedFigure", "List supported figures", "GET",
                        "/api/supported-figures", "Return supported figure names", List.of(), List.of("AC-1"))),
                List.of(new ImplementationPlan.Page("Figure Selector", "Choose a 3D figure to walk around the screen.",
                        List.of(), List.of("AC-1"))),
                List.of(new ImplementationPlan.AcceptanceCriterion("AC-1",
                        "Select a figure, watch it walk, and clear the animated scene.", List.of())),
                List.of(), List.of(), List.of(), List.of());
        TestAuthoringManifest base = TestAuthoringFixtures.manifest();
        List<AuthoredTest> authored = base.tests().stream().map(test -> "FRONTEND_COMPONENT".equals(test.kind())
                ? new AuthoredTest("frontend/src/App.test.jsx", test.kind(), List.of("AC-1"), List.of("Figure Selector"),
                        List.of(), "RED", "import { test, expect } from 'vitest';\n"
                                + "test('renders 3D figure animation', () => { expect(document.querySelector('[data-testid=\\\"3d-figure-animation\\\"]')).toBeTruthy(); });\n")
                : "FRONTEND_API".equals(test.kind()) || "E2E".equals(test.kind())
                        ? new AuthoredTest(test.path(), test.kind(), List.of("AC-1"), test.pageNames(),
                                List.of(new TestAuthoringManifest.ApiCheck("GET", "/api/supported-figures")),
                                test.expectedInitialStatus(), test.contents())
                : test).toList();
        TestAuthoringManifest candidate = new TestAuthoringManifest("1.0", "1.0",
                List.of(new CriterionDisposition("AC-1", "AUTOMATED", "")), authored);

        TestAuthoringManifest result = agent((system, user) -> write(candidate)).author(plan);

        AuthoredTest component = result.tests().stream().filter(test -> "FRONTEND_COMPONENT".equals(test.kind()))
                .findFirst().orElseThrow();
        assertTrue(component.contents().contains("Choose Horse"));
        assertTrue(component.contents().contains("Choose Dog"));
        assertTrue(component.contents().contains("Clear"));
        assertTrue(component.contents().contains("vi.mock("));
        assertFalse(component.contents().contains("data-testid"));
        assertFalse(component.contents().contains("3d-figure-animation"));
    }

    @Test
    void replacesDescribeOnlyFrontendApiSuitesWithExecutableContractTests() throws Exception {
        TestAuthoringManifest base = TestAuthoringFixtures.manifest();
        AuthoredTest original = base.tests().stream().filter(test -> "FRONTEND_API".equals(test.kind()))
                .findFirst().orElseThrow();
        AuthoredTest emptySuite = new AuthoredTest(original.path(), original.kind(), original.criterionIds(),
                original.pageNames(), original.apiChecks(), original.expectedInitialStatus(),
                "import { describe } from 'vitest';\n"
                        + "describe('supported figures API', () => {});\n");
        TestAuthoringManifest invalid = replace(base, base.tests().indexOf(original), emptySuite);

        TestAuthoringManifest result = agent((system, user) -> write(invalid)).author(TestAuthoringFixtures.plan());

        AuthoredTest executable = result.tests().stream().filter(test -> "FRONTEND_API".equals(test.kind())
                && test.path().equals("frontend/src/factory-api-contract.test.js")).findFirst().orElseThrow();
        assertTrue(executable.contents().contains("it(\"GET /api/books\""));
        assertTrue(executable.contents().contains("vi.stubGlobal('fetch', fetchMock)"));
    }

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

        assertEquals(expected.criteria(), result.criteria());
        assertEquals(testsWithoutFactoryGenerated(expected), testsWithoutFactoryGenerated(result));
        assertTrue(result.tests().stream().anyMatch(test -> "E2E".equals(test.kind())
                && test.path().startsWith("e2e/factory-generated-ui")));
        assertTrue(system.get().contains("shared factory rules"));
        assertTrue(system.get().contains("tester role rules"));
        assertTrue(system.get().contains("expected to be RED"));
        assertTrue(user.get().contains("/api/books"));
        assertTrue(user.get().contains("AC-1"));
    }

    @Test
    void reconstructsOmittedCriteriaFromTheValidatedPlanAndAuthoredTests() throws Exception {
        TestAuthoringManifest incomplete = new TestAuthoringManifest("1.0", "1.0", List.of(),
                TestAuthoringFixtures.manifest().tests());
        AtomicInteger calls = new AtomicInteger();

        TestAuthoringManifest result = agent((system, user) -> {
            calls.incrementAndGet();
            return write(incomplete);
        }).author(TestAuthoringFixtures.plan());

        assertEquals(TestAuthoringFixtures.manifest().criteria(), result.criteria());
        assertEquals(1, calls.get());
    }

    @Test
    void buildsAPlanDerivedSuiteWhenTheModelKeepsReturningMalformedManifests() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        TestAuthoringManifest result = agent((system, user) -> {
            calls.incrementAndGet();
            return "{\"schemaVersion\":\"1.0\",\"planSchemaVersion\":\"1.0\",\"criteria\":[],\"tests\":[],\"invented\":true}";
        }).author(TestAuthoringFixtures.plan());

        assertEquals(5, calls.get());
        assertEquals(List.of("AC-1"), result.criteria().stream()
                .filter(criterion -> "AUTOMATED".equals(criterion.disposition()))
                .map(CriterionDisposition::criterionId).toList());
        assertTrue(result.tests().stream().anyMatch(test -> "BACKEND_INTEGRATION".equals(test.kind())));
        assertTrue(result.tests().stream().anyMatch(test -> "FRONTEND_API".equals(test.kind())));
        assertTrue(result.tests().stream().anyMatch(test -> "FRONTEND_COMPONENT".equals(test.kind())));
        AuthoredTest e2e = result.tests().stream().filter(test -> "E2E".equals(test.kind()))
                .filter(test -> test.path().startsWith("e2e/factory-generated-ui")).findFirst().orElseThrow();
        assertTrue(e2e.contents().contains("rejects an empty required field"));
        assertTrue(e2e.contents().contains("keeps multiple records consistent through edits and deletes"));
    }

    @Test
    void replacesCrudAssumptionsWithHappyNegativeAndComplexCatalogSearchJourneys() throws Exception {
        ImplementationPlan base = TestAuthoringFixtures.plan();
        ImplementationPlan searchPlan = new ImplementationPlan(base.schemaVersion(), base.appName(), base.purpose(),
                base.sourceRequirementIds(), List.of(new ImplementationPlan.PlannedEntity("Book", "A book in a local catalog",
                        List.of(new ImplementationPlan.PlannedField("title", "string", List.of()),
                                new ImplementationPlan.PlannedField("description", "string", List.of()),
                                new ImplementationPlan.PlannedField("photo", "string", List.of())), List.of())),
                base.apiOperations(),
                List.of(new ImplementationPlan.Page("Library", "Search the local catalog by described traits.",
                        List.of(), List.of("AC-1"))),
                List.of(new ImplementationPlan.AcceptanceCriterion("AC-1", "Return the top three catalog matches and details.",
                        List.of("feature:Search catalog"))),
                base.assumptions(), base.unsupportedRequirements(), base.blockers(), base.dependencies());

        TestAuthoringManifest result = agent((system, user) -> write(TestAuthoringFixtures.manifest())).author(searchPlan);
        AuthoredTest e2e = result.tests().stream().filter(test -> "E2E".equals(test.kind()))
                .filter(test -> test.path().startsWith("e2e/factory-generated-ui")).findFirst().orElseThrow();

        assertTrue(e2e.contents().contains("search returns up to three locally ranked catalog matches"));
        assertTrue(e2e.contents().contains("an unmatched description shows the empty-results message"));
        assertTrue(e2e.contents().contains("a complex search journey replaces results"));
        assertTrue(e2e.contents().contains("BACKEND: preload between 50 and 100 catalog records"));
        assertTrue(e2e.contents().contains("function unmatchedSearchText(catalog)"));
        assertTrue(e2e.contents().contains("unmatchedSearchText(catalog)"));
        assertFalse(e2e.contents().contains("factory-no-such-cat-trait"));
        assertFalse(e2e.contents().contains(".crud-record"));
        assertEquals(List.of("AC-1"), e2e.criterionIds());
        assertEquals(List.of(new TestAuthoringManifest.ApiCheck("GET", "/api/books")), e2e.apiChecks());
    }

    @Test
    void replacesCrudAssumptionsWithSupportedFigureAndAnimationJourneys() throws Exception {
        ImplementationPlan base = TestAuthoringFixtures.plan();
        ImplementationPlan selectorPlan = new ImplementationPlan(base.schemaVersion(), base.appName(), base.purpose(),
                base.sourceRequirementIds(), base.entities(), base.apiOperations(),
                List.of(new ImplementationPlan.Page("Library", "Choose a 3D figure and watch it walk.",
                        List.of(), List.of("AC-1"))),
                List.of(new ImplementationPlan.AcceptanceCriterion("AC-1", "Select, animate, switch, and clear a figure.",
                        List.of("feature:3D animated selector"))),
                base.assumptions(), base.unsupportedRequirements(), base.blockers(), base.dependencies());

        TestAuthoringManifest result = agent((system, user) -> write(TestAuthoringFixtures.manifest())).author(selectorPlan);
        AuthoredTest e2e = result.tests().stream().filter(test -> "E2E".equals(test.kind()))
                .filter(test -> test.path().startsWith("e2e/factory-generated-ui")).findFirst().orElseThrow();

        assertTrue(e2e.contents().contains("only backend-supported figures are offered"));
        assertTrue(e2e.contents().contains("animated canvas and Clear stops it"));
        assertTrue(e2e.contents().contains("full clear-and-reselect journey"));
        assertTrue(e2e.contents().contains("BACKEND: supported figures collection GET must succeed"));
        assertFalse(e2e.contents().contains(".crud-record"));
        assertEquals(List.of("AC-1"), e2e.criterionIds());
    }

    @Test
    void reconcilesDuplicateAndUnknownDispositionIdsToTheExactPlanCriteria() throws Exception {
        ImplementationPlan basePlan = TestAuthoringFixtures.plan();
        ImplementationPlan plan = new ImplementationPlan(basePlan.schemaVersion(), basePlan.appName(), basePlan.purpose(),
                basePlan.sourceRequirementIds(), basePlan.entities(), basePlan.apiOperations(), basePlan.pages(),
                List.of(basePlan.acceptanceCriteria().getFirst(),
                        new ImplementationPlan.AcceptanceCriterion("AC-2", "No payment integrations are included.", List.of("constraint:no payments"))),
                basePlan.assumptions(), basePlan.unsupportedRequirements(), basePlan.blockers(), basePlan.dependencies());
        TestAuthoringManifest response = new TestAuthoringManifest("1.0", "1.0", List.of(
                new TestAuthoringManifest.CriterionDisposition("invented-id", "AUTOMATED", ""),
                new TestAuthoringManifest.CriterionDisposition("AC-1", "AUTOMATED", ""),
                new TestAuthoringManifest.CriterionDisposition("AC-1", "MANUAL", "Duplicate model entry.")),
                TestAuthoringFixtures.manifest().tests());

        TestAuthoringManifest result = agent((system, user) -> write(response)).author(plan);

        assertEquals(List.of("AC-1", "AC-2"), result.criteria().stream()
                .map(TestAuthoringManifest.CriterionDisposition::criterionId).toList());
        assertEquals("AUTOMATED", result.criteria().get(0).disposition());
        assertEquals("MANUAL", result.criteria().get(1).disposition());
        assertTrue(result.criteria().get(1).reason().contains("human review"));
    }

    @Test
    void repairsDuplicateTestPathsWhenTheModelRepeatsAFile() throws Exception {
        TestAuthoringManifest expected = TestAuthoringFixtures.manifest();
        java.util.ArrayList<AuthoredTest> duplicatedTests = new java.util.ArrayList<>(expected.tests());
        duplicatedTests.add(expected.tests().get(2));
        TestAuthoringManifest duplicatePath = new TestAuthoringManifest("1.0", "1.0", expected.criteria(), duplicatedTests);
        AtomicInteger calls = new AtomicInteger();

        TestAuthoringManifest result = agent((system, user) -> {
            calls.incrementAndGet();
            return write(duplicatePath);
        }).author(TestAuthoringFixtures.plan());

        assertEquals(1, calls.get());
        assertEquals(result.tests().size(), result.tests().stream().map(AuthoredTest::path).distinct().count());
        assertTrue(result.tests().stream().anyMatch(test -> "frontend/src/LibraryGenerated2.test.jsx".equals(test.path())));
        assertTrue(result.tests().stream().anyMatch(test -> "E2E".equals(test.kind())));
    }

    @Test
    void renamesJavascriptTestFilesThatContainJsx() throws Exception {
        TestAuthoringManifest base = TestAuthoringFixtures.manifest();
        AuthoredTest component = base.tests().stream().filter(test -> "FRONTEND_COMPONENT".equals(test.kind()))
                .findFirst().orElseThrow();
        AuthoredTest jsxInJs = new AuthoredTest("frontend/src/Library.test.js", component.kind(), component.criterionIds(),
                component.pageNames(), component.apiChecks(), component.expectedInitialStatus(),
                "import { render, screen } from '@testing-library/react';\n"
                        + "it('renders Library', () => { render(<main><h1>Library</h1></main>); "
                        + "expect(screen.getByRole('heading', { name: 'Library' })).toBeInTheDocument(); });\n");
        TestAuthoringManifest invalid = replace(base, base.tests().indexOf(component), jsxInJs);

        TestAuthoringManifest result = agent((system, user) -> write(invalid)).author(TestAuthoringFixtures.plan());

        AuthoredTest normalized = result.tests().stream().filter(test -> "FRONTEND_COMPONENT".equals(test.kind()))
                .findFirst().orElseThrow();
        assertEquals("frontend/src/Library.test.jsx", normalized.path());
        assertTrue(normalized.contents().contains("render(<main>"));
    }

    @Test
    void replacesAmbiguousRegexTextMatcherWithExactPlannedHeadingAssertion() throws Exception {
        TestAuthoringManifest base = TestAuthoringFixtures.manifest();
        AuthoredTest component = base.tests().stream().filter(test -> "FRONTEND_COMPONENT".equals(test.kind()))
                .findFirst().orElseThrow();
        AuthoredTest ambiguous = new AuthoredTest(component.path(), component.kind(), component.criterionIds(),
                component.pageNames(), component.apiChecks(), component.expectedInitialStatus(),
                "import { render, screen } from '@testing-library/react';\n"
                        + "import App from './App';\n"
                        + "it('renders Books', () => { render(<App />); expect(screen.getByText(/Books/i)).toBeInTheDocument(); });\n");
        TestAuthoringManifest invalid = replace(base, base.tests().indexOf(component), ambiguous);

        TestAuthoringManifest result = agent((system, user) -> write(invalid)).author(TestAuthoringFixtures.plan());

        AuthoredTest normalized = result.tests().stream().filter(test -> "FRONTEND_COMPONENT".equals(test.kind()))
                .findFirst().orElseThrow();
        assertTrue(normalized.contents().contains("getAllByRole('heading', { name: \"Library\", exact: true })"));
        assertFalse(normalized.contents().contains("getByText(/Books/i)"));
    }

    @Test
    void rewritesComponentTestsThatImportUnplannedScreenModulesToUseApp() throws Exception {
        TestAuthoringManifest base = TestAuthoringFixtures.manifest();
        AuthoredTest component = base.tests().stream().filter(test -> "FRONTEND_COMPONENT".equals(test.kind()))
                .findFirst().orElseThrow();
        AuthoredTest unsupportedModule = new AuthoredTest(component.path(), component.kind(), component.criterionIds(),
                component.pageNames(), component.apiChecks(), component.expectedInitialStatus(),
                "import { render } from '@testing-library/react';\n"
                        + "import Library from './Library';\n"
                        + "it('renders Library', () => { render(<Library />); });\n");
        TestAuthoringManifest invalid = replace(base, base.tests().indexOf(component), unsupportedModule);

        TestAuthoringManifest result = agent((system, user) -> write(invalid)).author(TestAuthoringFixtures.plan());

        AuthoredTest normalized = result.tests().stream().filter(test -> "FRONTEND_COMPONENT".equals(test.kind()))
                .findFirst().orElseThrow();
        assertTrue(normalized.contents().contains("import App from './App.jsx'"));
        assertTrue(normalized.contents().contains("name: \"Library\""));
        assertTrue(!normalized.contents().contains("import Library from './Library'"));
    }

    @Test
    void rewritesComponentTestsWhoseAppImportEscapesTheFrontendSourceRoot() throws Exception {
        TestAuthoringManifest base = TestAuthoringFixtures.manifest();
        AuthoredTest component = base.tests().stream().filter(test -> "FRONTEND_COMPONENT".equals(test.kind()))
                .findFirst().orElseThrow();
        AuthoredTest invalidRelativeImport = new AuthoredTest("frontend/src/searchCatBreeds.test.jsx", component.kind(),
                component.criterionIds(), component.pageNames(), component.apiChecks(), component.expectedInitialStatus(),
                "import { render, screen } from '@testing-library/react';\n"
                        + "import { test, expect } from 'vitest';\n"
                        + "import App from '../App';\n"
                        + "test('displays the search cat breeds screen', () => {\n"
                        + "  render(<App />);\n"
                        + "  expect(screen.getByText(/search cat breeds/i)).toBeInTheDocument();\n"
                        + "});\n");
        TestAuthoringManifest invalid = replace(base, base.tests().indexOf(component), invalidRelativeImport);

        TestAuthoringManifest result = agent((system, user) -> write(invalid)).author(TestAuthoringFixtures.plan());

        AuthoredTest normalized = result.tests().stream()
                .filter(test -> "frontend/src/searchCatBreeds.test.jsx".equals(test.path())).findFirst().orElseThrow();
        assertTrue(normalized.contents().contains("import App from './App.jsx'"));
        assertTrue(!normalized.contents().contains("import App from '../App'"));
        assertTrue(normalized.contents().contains("name: \"Library\""));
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
        TestAuthoringManifest result = agent((s, u) -> write(withManual)).author(plan);
        assertEquals(withManual.criteria(), result.criteria());
        assertEquals(testsWithoutFactoryGenerated(withManual), testsWithoutFactoryGenerated(result));
        assertTrue(result.tests().stream().anyMatch(test -> "E2E".equals(test.kind())));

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
    void rejectsPathTraversalAndReplacesUnplannedBackendIntegrationOperations() throws Exception {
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
        TestAuthoringManifest normalized = agent((s, u) -> write(badApi)).author(TestAuthoringFixtures.plan());
        AuthoredTest generated = normalized.tests().stream()
                .filter(test -> "BACKEND_INTEGRATION".equals(test.kind())).findFirst().orElseThrow();
        assertEquals(List.of(new TestAuthoringManifest.ApiCheck("GET", "/api/books")), generated.apiChecks());
        assertTrue(!generated.contents().contains("/api/admin"));
    }

    @Test
    void requiresBackendFrontendPageAndEndToEndCoverageForThePlan() throws Exception {
        TestAuthoringManifest valid = TestAuthoringFixtures.manifest();
        TestAuthoringManifest noFrontendApi = replace(valid, 1, new AuthoredTest("frontend/src/books.api.test.jsx",
                "FRONTEND_COMPONENT", List.of("AC-1"), List.of("Library"), List.of(), "RED", "it('test',()=>{});"));
        TestAuthoringManifest completed = agent((s, u) -> write(noFrontendApi)).author(TestAuthoringFixtures.plan());
        AuthoredTest contractTest = completed.tests().stream()
                .filter(test -> "FRONTEND_API".equals(test.kind()))
                .filter(test -> test.path().startsWith("frontend/src/factory-api-contract"))
                .findFirst().orElseThrow();
        assertTrue(contractTest.apiChecks().contains(new TestAuthoringManifest.ApiCheck("GET", "/api/books")));
        assertTrue(contractTest.contents().contains("apiRequest"));

        TestAuthoringManifest noEndToEnd = new TestAuthoringManifest("1.0", "1.0", valid.criteria(),
                valid.tests().stream().filter(test -> !"E2E".equals(test.kind())).toList());
        TestAuthoringManifest withGeneratedUiJourney = agent((s, u) -> write(noEndToEnd))
                .author(TestAuthoringFixtures.plan());
        AuthoredTest generatedJourney = withGeneratedUiJourney.tests().stream()
                .filter(test -> "E2E".equals(test.kind()))
                .filter(test -> test.path().startsWith("e2e/factory-generated-ui"))
                .findFirst().orElseThrow();
        assertTrue(generatedJourney.contents().contains("Save changes"));
        assertTrue(generatedJourney.contents().contains("dialog.accept"));
    }

    @Test
    void replacesModelBrowserTestsThatAssumeRoutesAndSelectorsOutsideTheGeneratedScaffold() throws Exception {
        TestAuthoringManifest base = TestAuthoringFixtures.manifest();
        List<AuthoredTest> tests = base.tests().stream().map(test -> "E2E".equals(test.kind())
                ? new AuthoredTest("e2e/books.spec.ts", "E2E", test.criterionIds(), List.of(), test.apiChecks(), "RED",
                        "import { test, expect } from '@playwright/test';\n"
                                + "test('legacy model path', async ({page}) => { await page.goto('/books'); "
                                + "await page.locator('ul.books-list').toContainText('1984'); });\n")
                : test).toList();

        TestAuthoringManifest result = agent((system, user) -> write(new TestAuthoringManifest(
                base.schemaVersion(), base.planSchemaVersion(), base.criteria(), tests))).author(TestAuthoringFixtures.plan());

        assertTrue(result.tests().stream().noneMatch(test -> "e2e/books.spec.ts".equals(test.path())));
        AuthoredTest journey = result.tests().stream().filter(test -> "E2E".equals(test.kind())).findFirst().orElseThrow();
        assertTrue(journey.contents().contains("page.goto('/')"));
        assertTrue(journey.contents().contains(".crud-record"));
        assertTrue(journey.contents().contains("keeps multiple records consistent through edits and deletes"));
    }

    @Test
    void replacesApparentlyCompleteModelBrowserSuiteWithPlanDerivedJourneys() throws Exception {
        TestAuthoringManifest base = TestAuthoringFixtures.manifest();
        AuthoredTest original = base.tests().stream().filter(test -> "E2E".equals(test.kind())).findFirst().orElseThrow();
        AuthoredTest modelSuite = new AuthoredTest(original.path(), original.kind(), original.criterionIds(),
                original.pageNames(), original.apiChecks(), original.expectedInitialStatus(), """
                        import { expect, test } from '@playwright/test';
                        test('Books page displays correctly', async ({ page }) => {
                          await page.goto('/');
                          await expect(page.locator('h1:has-text("Books")')).toBeVisible();
                        });
                        test('rejects invalid book data', async ({ page }) => {
                          await page.goto('/');
                          await expect(page.locator('input[required]')).toBeVisible();
                        });
                        test('multiple books work in a complex journey', async ({ page }) => {
                          await page.goto('/');
                          await expect(page.locator('.crud-record')).toHaveCount(2);
                        });
                        """);
        int index = base.tests().indexOf(original);
        TestAuthoringManifest response = replace(base, index, modelSuite);

        TestAuthoringManifest result = agent((system, user) -> write(response)).author(TestAuthoringFixtures.plan());

        assertTrue(result.tests().stream().noneMatch(test -> "e2e/books.spec.ts".equals(test.path())));
        AuthoredTest generated = result.tests().stream().filter(test -> "E2E".equals(test.kind())).findFirst().orElseThrow();
        assertTrue(generated.path().startsWith("e2e/factory-generated-ui"));
        assertFalse(generated.contents().contains("Books page displays correctly"));
        assertFalse(generated.contents().contains("h1:has-text(\"Books\")"));
        assertTrue(generated.contents().contains("Book rejects an empty required field"));
        assertTrue(generated.contents().contains("Book CRUD works through the UI"));
        assertTrue(generated.contents().contains("Book keeps multiple records consistent through edits and deletes"));
        String complexJourney = generated.contents().substring(generated.contents().indexOf(
                "Book keeps multiple records consistent through edits and deletes"));
        assertTrue(complexJourney.contains("const editedRecord = records.nth(initialCount)"));
        assertTrue(complexJourney.contains("editedRecord.getByRole('button', { name: /^Edit/ })"));
        assertTrue(complexJourney.contains("await expect(editedRecord).toContainText"));
        assertTrue(complexJourney.contains("Save changes"));
    }

    @Test
    void acceptsApiTestThatUsesTheSharedFetchClient() throws Exception {
        TestAuthoringManifest base = TestAuthoringFixtures.manifest();
        AuthoredTest apiTest = base.tests().get(1);
        AuthoredTest sharedClientTest = new AuthoredTest(apiTest.path(), apiTest.kind(), apiTest.criterionIds(),
                apiTest.pageNames(), apiTest.apiChecks(), apiTest.expectedInitialStatus(),
                "import { expect, it, vi } from 'vitest';\n"
                        + "import { apiRequest } from './api.js';\n"
                        + "it('calls the shared books client', async () => {\n"
                        + "  const fetchMock = vi.fn().mockResolvedValue({ status: 200, ok: true, text: async () => '' });\n"
                        + "  vi.stubGlobal('fetch', fetchMock);\n"
                        + "  await apiRequest('GET', '/api/books');\n"
                        + "  expect(fetchMock).toHaveBeenCalled();\n"
                        + "});\n");
        TestAuthoringManifest manifest = replace(base, 1, sharedClientTest);

        TestAuthoringManifest result = agent((s, u) -> write(manifest)).author(TestAuthoringFixtures.plan());
        assertEquals(manifest.criteria(), result.criteria());
        assertEquals(testsWithoutFactoryGenerated(manifest), testsWithoutFactoryGenerated(result));
        AuthoredTest generated = result.tests().stream().filter(test -> "FRONTEND_API".equals(test.kind())).findFirst().orElseThrow();
        assertTrue(generated.contents().contains("apiRequest(\"GET\", \"/api/books\")"));
        assertTrue(generated.contents().contains("fetchMock"));
        assertTrue(result.tests().stream().anyMatch(test -> "E2E".equals(test.kind())));
    }

    @Test
    void replacesAxiosAndJestApiTestsWithTheSupportedFetchContractTest() throws Exception {
        TestAuthoringManifest base = TestAuthoringFixtures.manifest();
        AuthoredTest original = base.tests().stream().filter(test -> "FRONTEND_API".equals(test.kind()))
                .findFirst().orElseThrow();
        AuthoredTest incompatible = new AuthoredTest(original.path(), original.kind(), original.criterionIds(),
                original.pageNames(), original.apiChecks(), original.expectedInitialStatus(),
                "import { describe, it, expect } from 'vitest';\n"
                        + "import axios from 'axios';\nimport VehicleApi from './VehicleApi';\n"
                        + "jest.mock('axios');\n"
                        + "it('lists vehicles', async () => { const result = await VehicleApi.list(); expect(result).toEqual([]); });\n");
        TestAuthoringManifest invalid = replace(base, base.tests().indexOf(original), incompatible);

        TestAuthoringManifest result = agent((system, user) -> write(invalid)).author(TestAuthoringFixtures.plan());

        List<AuthoredTest> apiTests = result.tests().stream().filter(test -> "FRONTEND_API".equals(test.kind())).toList();
        assertEquals(1, apiTests.size());
        assertEquals("frontend/src/factory-api-contract.test.js", apiTests.getFirst().path());
        assertEquals(List.of(new TestAuthoringManifest.ApiCheck("GET", "/api/books")), apiTests.getFirst().apiChecks());
        assertTrue(apiTests.getFirst().contents().contains("import { apiRequest } from './api.js'"));
        assertTrue(apiTests.getFirst().contents().contains("vi.stubGlobal('fetch', fetchMock)"));
        assertTrue(!apiTests.getFirst().contents().contains("axios"));
        assertTrue(!apiTests.getFirst().contents().contains("jest"));
    }

    @Test
    void replacesUnmockedRelativeFetchTestsWithNodeSafeContractTests() throws Exception {
        TestAuthoringManifest base = TestAuthoringFixtures.manifest();
        AuthoredTest original = base.tests().stream().filter(test -> "FRONTEND_API".equals(test.kind()))
                .findFirst().orElseThrow();
        AuthoredTest relativeFetch = new AuthoredTest(original.path(), original.kind(), original.criterionIds(),
                original.pageNames(), original.apiChecks(), original.expectedInitialStatus(),
                "import { test, expect } from 'vitest';\n"
                        + "test('adds a book', async () => { const response = await fetch('/api/books', { method: 'POST' }); expect(response.status).toBe(201); });\n");
        TestAuthoringManifest invalid = replace(base, base.tests().indexOf(original), relativeFetch);

        TestAuthoringManifest result = agent((system, user) -> write(invalid)).author(TestAuthoringFixtures.plan());

        AuthoredTest normalized = result.tests().stream().filter(test -> "FRONTEND_API".equals(test.kind())).findFirst().orElseThrow();
        assertEquals("frontend/src/factory-api-contract.test.js", normalized.path());
        assertTrue(normalized.contents().contains("vi.stubGlobal('fetch', fetchMock)"));
        assertTrue(normalized.contents().contains("apiRequest"));
    }

    @Test
    void replacesApiTestsWhoseRelativeImportsResolveToTheWrongFile() throws Exception {
        TestAuthoringManifest base = TestAuthoringFixtures.manifest();
        AuthoredTest original = base.tests().stream().filter(test -> "FRONTEND_API".equals(test.kind()))
                .findFirst().orElseThrow();
        AuthoredTest nestedApiTest = new AuthoredTest("frontend/src/api/PlantApi.test.js", original.kind(),
                original.criterionIds(), original.pageNames(), original.apiChecks(), original.expectedInitialStatus(),
                "import { it, expect } from 'vitest';\n"
                        + "import { listBooks } from './api';\n"
                        + "it('lists books', async () => { expect(await listBooks()).toEqual([]); });\n");
        TestAuthoringManifest invalid = replace(base, base.tests().indexOf(original), nestedApiTest);

        TestAuthoringManifest result = agent((system, user) -> write(invalid)).author(TestAuthoringFixtures.plan());

        AuthoredTest normalized = result.tests().stream().filter(test -> "FRONTEND_API".equals(test.kind())
                && test.path().equals("frontend/src/factory-api-contract.test.js")).findFirst().orElseThrow();
        assertTrue(normalized.contents().contains("import { apiRequest } from './api.js'"));
        assertTrue(!normalized.contents().contains("./api'"));
    }

    @Test
    void repairsDuplicatedSrcImportsAndReplacesUnsupportedApiHelperCalls() throws Exception {
        TestAuthoringManifest base = TestAuthoringFixtures.manifest();
        List<AuthoredTest> tests = base.tests().stream().map(original -> {
            if ("FRONTEND_API".equals(original.kind())) {
                return new AuthoredTest("frontend/src/__tests__/RecipeAPI.test.jsx", original.kind(), original.criterionIds(),
                        original.pageNames(), original.apiChecks(), original.expectedInitialStatus(),
                        "import { api } from '../src/api';\n"
                                + "import { it, expect } from 'vitest';\n"
                                + "it('lists recipes', async () => { const result = await api.get('/api/recipes'); expect(result.status).toBe(200); });\n");
            }
            if ("FRONTEND_COMPONENT".equals(original.kind())) {
                return new AuthoredTest("frontend/src/__tests__/RecipeComponents.test.jsx", original.kind(), original.criterionIds(),
                        original.pageNames(), original.apiChecks(), original.expectedInitialStatus(),
                        "import { render, screen } from '@testing-library/react';\n"
                                + "import App from '../src/App';\n"
                                + "import { it, expect } from 'vitest';\n"
                                + "it('renders the library', () => { render(<App />); expect(screen.getByRole('main')).toBeInTheDocument(); });\n");
            }
            return original;
        }).toList();
        TestAuthoringManifest invalid = new TestAuthoringManifest(base.schemaVersion(), base.planSchemaVersion(), base.criteria(), tests);

        TestAuthoringManifest result = agent((system, user) -> write(invalid)).author(TestAuthoringFixtures.plan());

        AuthoredTest apiTest = result.tests().stream().filter(test -> "FRONTEND_API".equals(test.kind())).findFirst().orElseThrow();
        assertEquals("frontend/src/factory-api-contract.test.js", apiTest.path());
        assertTrue(apiTest.contents().contains("import { apiRequest } from './api.js'"));
        assertTrue(!apiTest.contents().contains("api.get("));
        AuthoredTest componentTest = result.tests().stream().filter(test -> "FRONTEND_COMPONENT".equals(test.kind())).findFirst().orElseThrow();
        assertTrue(componentTest.contents().contains("from '../App'"));
        assertTrue(!componentTest.contents().contains("../src/App"));
    }

    @Test
    void acceptsParameterizedFrontendTestCases() throws Exception {
        TestAuthoringManifest base = TestAuthoringFixtures.manifest();
        AuthoredTest original = base.tests().get(1);
        AuthoredTest parameterized = new AuthoredTest(original.path(), original.kind(), original.criterionIds(),
                original.pageNames(), original.apiChecks(), original.expectedInitialStatus(),
                "import { it, expect, vi } from 'vitest';\n"
                        + "import { apiRequest } from './api.js';\n"
                        + "it.each([['GET', '/api/books']])('%s %s', async (method, path) => {\n"
                        + "  const fetchMock = vi.fn().mockResolvedValue({ status: 200, ok: true, text: async () => '' });\n"
                        + "  vi.stubGlobal('fetch', fetchMock);\n"
                        + "  await apiRequest(method, path);\n"
                        + "  expect(fetchMock).toHaveBeenCalled();\n"
                        + "});\n");
        TestAuthoringManifest manifest = replace(base, 1, parameterized);

        TestAuthoringManifest result = agent((s, u) -> write(manifest)).author(TestAuthoringFixtures.plan());
        assertEquals(manifest.criteria(), result.criteria());
        assertEquals(testsWithoutFactoryGenerated(manifest), testsWithoutFactoryGenerated(result));
        AuthoredTest accepted = result.tests().stream().filter(test -> "FRONTEND_API".equals(test.kind())).findFirst().orElseThrow();
        assertTrue(accepted.contents().contains("it(\"GET /api/books\""));
        assertTrue(accepted.contents().contains("apiRequest(\"GET\", \"/api/books\")"));
        assertTrue(result.tests().stream().anyMatch(test -> "E2E".equals(test.kind())));
    }

    @Test
    void replacesUnsupportedSpringContextTestsWithExecutableContractCoverage() throws Exception {
        TestAuthoringManifest base = TestAuthoringFixtures.manifest();
        AuthoredTest broken = new AuthoredTest("backend/src/test/java/generated/app/book/BookControllerTest.java",
                "BACKEND_UNIT", List.of("AC-1"), List.of(), List.of(), "RED",
                "import org.springframework.boot.test.autoconfigure.webmvc.WebMvcTest;\n@WebMvcTest\n"
                        + "class BookControllerTest { @org.junit.jupiter.api.Test void listsBooks() { } }\n");
        AuthoredTest unconfigured = new AuthoredTest("backend/src/test/java/com/example/book/BookControllerSliceTest.java",
                "BACKEND_UNIT", List.of("AC-1"), List.of(), List.of(), "RED",
                "import org.junit.jupiter.api.Test;\nimport org.springframework.boot.test.context.SpringBootTest;\n"
                        + "import org.springframework.test.web.servlet.MockMvc;\n@SpringBootTest\n"
                        + "class BookControllerSliceTest { MockMvc mvc; @Test void listsBooks() { } }\n");
        AuthoredTest configuredMockMvc = new AuthoredTest("backend/src/test/java/com/example/book/BookMockMvcTest.java",
                "BACKEND_UNIT", List.of("AC-1"), List.of(), List.of(), "RED",
                "import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;\n"
                        + "@RunWith(SpringRunner.class)\n@SpringBootTest(classes = generated.app.GeneratedApplication.class)\n"
                        + "@AutoConfigureMockMvc\nclass BookMockMvcTest { @Autowired MockMvc mvc; "
                        + "@Test void listsBooks() throws Exception { mvc.perform(get(\"/api/books\")); } }\n");
        TestAuthoringManifest withInvalidTests = replace(base, 0, broken);
        java.util.ArrayList<AuthoredTest> invalidTests = new java.util.ArrayList<>(withInvalidTests.tests());
        invalidTests.add(1, unconfigured);
        invalidTests.add(2, configuredMockMvc);
        TestAuthoringManifest modelManifest = new TestAuthoringManifest(withInvalidTests.schemaVersion(),
                withInvalidTests.planSchemaVersion(), withInvalidTests.criteria(), invalidTests);
        TestAuthoringManifest result = agent((s, u) -> write(modelManifest))
                .author(TestAuthoringFixtures.plan());

        AuthoredTest generated = result.tests().stream().filter(test -> "BACKEND_INTEGRATION".equals(test.kind())).findFirst().orElseThrow();
        assertEquals("backend/src/test/java/generated/app/book/BookContractIntegrationTest.java", generated.path());
        assertTrue(generated.contents().contains("@SpringBootTest(classes = generated.app.GeneratedApplication.class)"));
        assertTrue(generated.contents().contains("request(HttpMethod.GET, \"/api/books\")"));
        assertTrue(!generated.contents().contains("{...}"));
        assertTrue(result.tests().stream().noneMatch(test -> test.path().endsWith("BookControllerTest.java")));
        assertTrue(result.tests().stream().noneMatch(test -> test.path().endsWith("BookMockMvcTest.java")));
        assertTrue(result.tests().stream().noneMatch(test -> test.path().endsWith("BookControllerSliceTest.java")));
    }

    @Test
    void removesClasslessAndPlaceholderBackendTestSnippets() throws Exception {
        TestAuthoringManifest base = TestAuthoringFixtures.manifest();
        AuthoredTest methodOnly = new AuthoredTest("backend/src/test/java/com/example/book/BookControllerGenerated2Test.java",
                "BACKEND_UNIT", List.of("AC-1"), List.of(), List.of(), "RED",
                "@Test\npublic void testAddBook() throws Exception { mockMvc.perform(post(\"/api/books\")); }\n");
        AuthoredTest placeholder = new AuthoredTest("backend/src/test/java/com/example/book/BookCrudTest.java",
                "BACKEND_UNIT", List.of("AC-1"), List.of(), List.of(), "RED",
                "import static org.junit.jupiter.api.Assertions.fail;\n"
                        + "class BookCrudTest { @org.junit.jupiter.api.Test void addsBook() { fail(\"Add book test not implemented yet\"); } }\n");
        List<AuthoredTest> authored = new java.util.ArrayList<>(base.tests());
        authored.add(methodOnly);
        authored.add(placeholder);
        TestAuthoringManifest invalid = new TestAuthoringManifest(base.schemaVersion(), base.planSchemaVersion(),
                base.criteria(), authored);

        TestAuthoringManifest result = agent((system, user) -> write(invalid)).author(TestAuthoringFixtures.plan());

        assertTrue(result.tests().stream().noneMatch(test -> test.path().equals(methodOnly.path())));
        assertTrue(result.tests().stream().noneMatch(test -> test.path().equals(placeholder.path())));
        assertTrue(result.tests().stream().anyMatch(test -> "BACKEND_INTEGRATION".equals(test.kind())));
    }

    @Test
    void generatedPageCoverageAssertsThePlannedVisibleHeading() throws Exception {
        TestAuthoringManifest base = TestAuthoringFixtures.manifest();
        List<AuthoredTest> withoutComponentTest = base.tests().stream()
                .filter(test -> !"FRONTEND_COMPONENT".equals(test.kind())).toList();
        TestAuthoringManifest response = new TestAuthoringManifest(base.schemaVersion(), base.planSchemaVersion(),
                base.criteria(), withoutComponentTest);

        TestAuthoringManifest result = agent((system, user) -> write(response)).author(TestAuthoringFixtures.plan());

        AuthoredTest componentTest = result.tests().stream()
                .filter(test -> "FRONTEND_COMPONENT".equals(test.kind())).findFirst().orElseThrow();
        assertTrue(componentTest.contents().contains("name: \"Library\""));
        assertTrue(componentTest.contents().contains("getAllByRole('heading'"));
        assertTrue(componentTest.contents().contains("toBeGreaterThan(0)"));
    }

    @Test
    void normalizesConcreteResourceIdsToTheExactContractRouteTemplate() throws Exception {
        ImplementationPlan basePlan = TestAuthoringFixtures.plan();
        ImplementationPlan.ApiOperation original = basePlan.apiOperations().getFirst();
        ImplementationPlan plan = new ImplementationPlan(basePlan.schemaVersion(), basePlan.appName(), basePlan.purpose(),
                basePlan.sourceRequirementIds(), basePlan.entities(),
                List.of(new ImplementationPlan.ApiOperation(original.entity(), original.operation(), original.method(),
                        "/api/books/{bookId}", original.description(), original.sourceRequirementIds(), original.acceptanceCriterionIds())),
                basePlan.pages(), basePlan.acceptanceCriteria(), basePlan.assumptions(), basePlan.unsupportedRequirements(),
                basePlan.blockers(), basePlan.dependencies());
        TestAuthoringManifest base = TestAuthoringFixtures.manifest();
        List<AuthoredTest> tests = base.tests().stream().map(test -> new AuthoredTest(test.path(), test.kind(),
                test.criterionIds(), test.pageNames(),
                test.apiChecks().stream().map(check -> new TestAuthoringManifest.ApiCheck(check.method(), "/api/books/1")).toList(),
                test.expectedInitialStatus(), test.contents())).toList();
        TestAuthoringManifest concreteId = new TestAuthoringManifest(base.schemaVersion(), base.planSchemaVersion(), base.criteria(), tests);

        TestAuthoringManifest result = agent((s, u) -> write(concreteId)).author(plan);

        assertTrue(result.tests().stream().flatMap(test -> test.apiChecks().stream())
                .allMatch(check -> "/api/books/{bookId}".equals(check.path())));
        AuthoredTest generatedIntegration = result.tests().stream()
                .filter(test -> "BACKEND_INTEGRATION".equals(test.kind())).findFirst().orElseThrow();
        assertTrue(generatedIntegration.contents().contains("jsonPath(\"$['title']\")"));
        assertTrue(generatedIntegration.contents().contains("jsonPath(\"$['title']\").value(\"factory-test-created-0\"))"));
        assertTrue(!generatedIntegration.contents().contains("jsonPath(\"$['\"title\"']\")"));
    }

    @Test
    void downgradesAnUnlinkedAutomatedCriterionToManualWhenNoTestTargetExists() throws Exception {
        ImplementationPlan basePlan = TestAuthoringFixtures.plan();
        ImplementationPlan plan = new ImplementationPlan(basePlan.schemaVersion(), basePlan.appName(), basePlan.purpose(),
                basePlan.sourceRequirementIds(), basePlan.entities(), basePlan.apiOperations(), basePlan.pages(),
                List.of(basePlan.acceptanceCriteria().getFirst(),
                        new ImplementationPlan.AcceptanceCriterion("AC-2", "Search uses deterministic local matching",
                                List.of("constraint:Search uses deterministic local matching"))),
                basePlan.assumptions(), basePlan.unsupportedRequirements(), basePlan.blockers(), basePlan.dependencies());
        TestAuthoringManifest base = TestAuthoringFixtures.manifest();
        List<TestAuthoringManifest.CriterionDisposition> criteria = List.of(
                new TestAuthoringManifest.CriterionDisposition("AC-1", "AUTOMATED", ""),
                new TestAuthoringManifest.CriterionDisposition("AC-2", "AUTOMATED", ""));
        TestAuthoringManifest uncovered = new TestAuthoringManifest("1.0", "1.0", criteria, base.tests());
        AtomicInteger calls = new AtomicInteger();

        TestAuthoringManifest result = agent((system, user) -> {
            calls.incrementAndGet();
            return write(uncovered);
        }).author(plan);

        assertEquals("AUTOMATED", result.criteria().getFirst().disposition());
        assertEquals("MANUAL", result.criteria().get(1).disposition());
        assertTrue(result.criteria().get(1).reason().contains("human review"));
        assertTrue(result.tests().stream().noneMatch(test -> test.criterionIds().contains("AC-2")));
        assertEquals(1, calls.get());
    }

    @Test
    void linksOmittedAutomatedScreenCriterionToItsMatchingComponentTest() throws Exception {
        ImplementationPlan basePlan = TestAuthoringFixtures.plan();
        ImplementationPlan.Page basePage = basePlan.pages().getFirst();
        ImplementationPlan plan = new ImplementationPlan(basePlan.schemaVersion(), basePlan.appName(), basePlan.purpose(),
                basePlan.sourceRequirementIds(), basePlan.entities(), basePlan.apiOperations(),
                List.of(new ImplementationPlan.Page(basePage.name(), basePage.description(), List.of("feature:View reading list"),
                        List.of("AC-1"))),
                List.of(basePlan.acceptanceCriteria().getFirst(),
                        new ImplementationPlan.AcceptanceCriterion("AC-2", "Reader can see books in the library",
                                List.of("feature:View reading list"))),
                basePlan.assumptions(), basePlan.unsupportedRequirements(), basePlan.blockers(), basePlan.dependencies());
        TestAuthoringManifest base = TestAuthoringFixtures.manifest();
        List<AuthoredTest> testsWithoutPageMetadata = new java.util.ArrayList<>(base.tests());
        AuthoredTest originalComponent = testsWithoutPageMetadata.get(2);
        testsWithoutPageMetadata.set(2, new AuthoredTest(originalComponent.path(), originalComponent.kind(),
                originalComponent.criterionIds(), List.of(), originalComponent.apiChecks(),
                originalComponent.expectedInitialStatus(), originalComponent.contents()));
        TestAuthoringManifest output = new TestAuthoringManifest("1.0", "1.0",
                List.of(new TestAuthoringManifest.CriterionDisposition("AC-1", "AUTOMATED", ""),
                        new TestAuthoringManifest.CriterionDisposition("AC-2", "AUTOMATED", "")), testsWithoutPageMetadata);

        TestAuthoringManifest result = agent((s, u) -> write(output)).author(plan);

        AuthoredTest componentTest = result.tests().stream()
                .filter(test -> "FRONTEND_COMPONENT".equals(test.kind()))
                .filter(test -> test.criterionIds().contains("AC-2")).findFirst().orElseThrow();
        assertTrue(componentTest.pageNames().contains("Library"));
    }

    @Test
    void replacesDescribeOnlyFrontendComponentSuiteWithExecutableShellTest() throws Exception {
        TestAuthoringManifest base = TestAuthoringFixtures.manifest();
        List<AuthoredTest> malformedTests = base.tests().stream().map(test ->
                "FRONTEND_COMPONENT".equals(test.kind())
                        ? new AuthoredTest("frontend/src/screens/Library.test.jsx", test.kind(), test.criterionIds(),
                                test.pageNames(), test.apiChecks(), test.expectedInitialStatus(),
                                "import { describe } from 'vitest'; describe('Library', () => {});\n")
                        : test).toList();
        TestAuthoringManifest malformed = new TestAuthoringManifest(base.schemaVersion(), base.planSchemaVersion(),
                base.criteria(), malformedTests);

        TestAuthoringManifest result = agent((system, user) -> write(malformed)).author(TestAuthoringFixtures.plan());

        AuthoredTest componentTest = result.tests().stream()
                .filter(test -> "FRONTEND_COMPONENT".equals(test.kind())).findFirst().orElseThrow();
        assertEquals("frontend/src/screens/Library.test.jsx", componentTest.path());
        assertTrue(componentTest.contents().contains("import App from '../App.jsx'"));
        assertTrue(componentTest.contents().contains("it('renders the planned screen'"));
        assertTrue(componentTest.contents().contains("name: \"Library\""));
        assertEquals(List.of("AC-1"), componentTest.criterionIds());
        assertEquals(List.of("Library"), componentTest.pageNames());
    }

    @Test
    void canonicalizesComponentTestsToExactPlannedScreenHeadings() throws Exception {
        TestAuthoringManifest base = TestAuthoringFixtures.manifest();
        AuthoredTest original = base.tests().stream().filter(test -> "FRONTEND_COMPONENT".equals(test.kind()))
                .findFirst().orElseThrow();
        AuthoredTest caseSensitiveMismatch = new AuthoredTest(original.path(), original.kind(), original.criterionIds(),
                original.pageNames(), original.apiChecks(), original.expectedInitialStatus(),
                "import { render, screen } from '@testing-library/react';\n"
                        + "import App from './App.jsx';\n"
                        + "import { it, expect } from 'vitest';\n"
                        + "it('renders Library', () => { render(<App />); expect(screen.getByRole('heading', { name: 'library', exact: true })).toBeInTheDocument(); });\n");
        TestAuthoringManifest candidate = replace(base, base.tests().indexOf(original), caseSensitiveMismatch);

        TestAuthoringManifest result = agent((system, user) -> write(candidate)).author(TestAuthoringFixtures.plan());

        AuthoredTest normalized = result.tests().stream().filter(test -> "FRONTEND_COMPONENT".equals(test.kind()))
                .findFirst().orElseThrow();
        assertTrue(normalized.contents().contains("name: \"Library\""));
        assertTrue(!normalized.contents().contains("name: 'library'"));
    }

    @Test
    void createsConcreteScreenTestsForUncoveredPlannedPages() throws Exception {
        ImplementationPlan basePlan = TestAuthoringFixtures.plan();
        ImplementationPlan plan = new ImplementationPlan(basePlan.schemaVersion(), basePlan.appName(), basePlan.purpose(),
                basePlan.sourceRequirementIds(), basePlan.entities(), basePlan.apiOperations(),
                List.of(basePlan.pages().getFirst(), new ImplementationPlan.Page("Add Book", "Create a saved book",
                        List.of("screen:Add Book"), List.of("AC-2"))),
                List.of(basePlan.acceptanceCriteria().getFirst(), new ImplementationPlan.AcceptanceCriterion(
                        "AC-2", "Reader can open the Add Book screen", List.of("screen:Add Book"))),
                basePlan.assumptions(), basePlan.unsupportedRequirements(), basePlan.blockers(), basePlan.dependencies());
        TestAuthoringManifest base = TestAuthoringFixtures.manifest();
        TestAuthoringManifest candidate = new TestAuthoringManifest("1.0", "1.0",
                List.of(new TestAuthoringManifest.CriterionDisposition("AC-1", "AUTOMATED", ""),
                        new TestAuthoringManifest.CriterionDisposition("AC-2", "AUTOMATED", "")), base.tests());
        AtomicInteger calls = new AtomicInteger();

        TestAuthoringManifest result = agent((system, user) -> {
            calls.incrementAndGet();
            return write(candidate);
        }).author(plan);

        AuthoredTest generated = result.tests().stream()
                .filter(test -> "FRONTEND_COMPONENT".equals(test.kind()))
                .filter(test -> test.pageNames().contains("Add Book")).findFirst().orElseThrow();
        assertEquals(List.of("AC-2"), generated.criterionIds());
        assertTrue(generated.contents().contains("name: \"Add Book\""));
        assertTrue(generated.contents().contains("getAllByRole('heading'"));
        assertEquals(1, calls.get());
    }

    @Test
    void normalizesBackendUnitTestClassNamesToMavenTestConventions() throws Exception {
        TestAuthoringManifest base = TestAuthoringFixtures.manifest();
        List<AuthoredTest> tests = new java.util.ArrayList<>(base.tests());
        tests.add(new AuthoredTest("backend/src/test/java/com/example/GarageManagerControllerTests.java",
                "BACKEND_UNIT", List.of("AC-1"), List.of(), List.of(), "RED",
                "package com.example;\nimport org.junit.jupiter.api.Test;\n"
                        + "class GarageManagerControllerTests { @Test void generatedCase() {} }\n"));
        TestAuthoringManifest candidate = new TestAuthoringManifest(base.schemaVersion(), base.planSchemaVersion(),
                base.criteria(), tests);

        TestAuthoringManifest result = agent((system, user) -> write(candidate)).author(TestAuthoringFixtures.plan());

        AuthoredTest normalized = result.tests().stream().filter(test -> "BACKEND_UNIT".equals(test.kind()))
                .findFirst().orElseThrow();
        assertEquals("backend/src/test/java/com/example/GarageManagerControllerTest.java", normalized.path());
        assertTrue(normalized.contents().contains("class GarageManagerControllerTest"));
    }

    @Test
    void promotesManualCriterionWhenTheManifestAlreadyLinksAnAutomatedTest() throws Exception {
        TestAuthoringManifest base = TestAuthoringFixtures.manifest();
        TestAuthoringManifest inconsistent = new TestAuthoringManifest("1.0", "1.0",
                List.of(new TestAuthoringManifest.CriterionDisposition("AC-1", "MANUAL", "Requires manual review.")),
                base.tests());

        TestAuthoringManifest result = agent((s, u) -> write(inconsistent)).author(TestAuthoringFixtures.plan());

        assertEquals("AUTOMATED", result.criteria().getFirst().disposition());
        assertEquals("", result.criteria().getFirst().reason());
    }

    private List<AuthoredTest> testsWithoutFactoryGenerated(TestAuthoringManifest manifest) {
        return manifest.tests().stream()
                .filter(test -> !"E2E".equals(test.kind()) && !"FRONTEND_API".equals(test.kind())).toList();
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
