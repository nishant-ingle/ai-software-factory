package dev.softwarefactory.testing;

import dev.softwarefactory.planning.ImplementationPlan;
import dev.softwarefactory.testing.TestAuthoringManifest.ApiCheck;
import dev.softwarefactory.testing.TestAuthoringManifest.AuthoredTest;
import dev.softwarefactory.testing.TestAuthoringManifest.CriterionDisposition;
import java.util.List;

final class TestAuthoringFixtures {
    private TestAuthoringFixtures() {}

    static ImplementationPlan plan() {
        return new ImplementationPlan("1.0", "Book tracker", "Track books", List.of(),
                List.of(new ImplementationPlan.PlannedEntity("Book", "A saved book",
                        List.of(new ImplementationPlan.PlannedField("title", "string", List.of())), List.of())),
                List.of(new ImplementationPlan.ApiOperation("Book", "List books", "GET", "/api/books",
                        "List saved books", List.of(), List.of("AC-1"))),
                List.of(new ImplementationPlan.Page("Library", "Saved books", List.of(), List.of("AC-1"))),
                List.of(new ImplementationPlan.AcceptanceCriterion("AC-1", "Reader can see saved books", List.of())),
                List.of(), List.of(), List.of(), List.of());
    }

    static TestAuthoringManifest manifest() {
        List<CriterionDisposition> criteria = List.of(new CriterionDisposition("AC-1", "AUTOMATED", ""));
        List<ApiCheck> api = List.of(new ApiCheck("GET", "/api/books"));
        List<AuthoredTest> tests = List.of(
                new AuthoredTest("backend/src/test/java/generated/BookApiTest.java", "BACKEND_INTEGRATION",
                        List.of("AC-1"), List.of(), api, "RED", "package generated; class BookApiTest { @org.junit.jupiter.api.Test void listsBooks() { String route = \"/api/books\"; } }\n"),
                new AuthoredTest("frontend/src/books.api.test.jsx", "FRONTEND_API",
                        List.of("AC-1"), List.of(), api, "RED", "it('uses /api/books', () => {});\n"),
                new AuthoredTest("frontend/src/Library.test.jsx", "FRONTEND_COMPONENT",
                        List.of("AC-1"), List.of("Library"), List.of(), "RED", "it('renders Library', () => {});\n"),
                new AuthoredTest("e2e/books.spec.ts", "E2E", List.of("AC-1"), List.of(), api,
                        "RED", "test('lists books at /api/books', async () => {});\n"));
        return new TestAuthoringManifest("1.0", "1.0", criteria, tests);
    }
}
