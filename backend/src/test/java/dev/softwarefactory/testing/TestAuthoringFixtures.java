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
        ImplementationPlan plan = plan();
        List<CriterionDisposition> criteria = List.of(new CriterionDisposition("AC-1", "AUTOMATED", ""));
        List<ApiCheck> api = List.of(new ApiCheck("GET", "/api/books"));
        AuthoredTest backendIntegration;
        try {
            backendIntegration = new BackendIntegrationTestWriter(new com.fasterxml.jackson.databind.ObjectMapper()).create(plan).getFirst();
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new IllegalStateException(error);
        }
        List<AuthoredTest> tests = List.of(
                backendIntegration,
                new AuthoredTest("frontend/src/books.api.test.jsx", "FRONTEND_API",
                        List.of("AC-1"), List.of(), api, "RED",
                        "import { afterEach, expect, it, vi } from 'vitest';\n"
                                + "import { apiRequest } from './api.js';\n"
                                + "afterEach(() => vi.unstubAllGlobals());\n"
                                + "it('GET /api/books', async () => {\n"
                                + "  const fetchMock = vi.fn().mockResolvedValue({ status: 200, ok: true, text: async () => '' });\n"
                                + "  vi.stubGlobal('fetch', fetchMock);\n"
                                + "  await apiRequest('GET', '/api/books');\n"
                                + "  expect(fetchMock).toHaveBeenCalledWith('/api/books', expect.objectContaining({ method: 'GET' }));\n"
                                + "});\n"),
                new AuthoredTest("frontend/src/Library.test.jsx", "FRONTEND_COMPONENT",
                        List.of("AC-1"), List.of("Library"), List.of(), "RED", "import { it } from 'vitest';\nit('renders Library', () => {});\n"),
                new AuthoredTest("e2e/books.spec.ts", "E2E", List.of("AC-1"), List.of(), api,
                        "RED", "test('lists books at /api/books', async () => {});\n"));
        return new TestAuthoringManifest("1.0", "1.0", criteria, tests);
    }
}
