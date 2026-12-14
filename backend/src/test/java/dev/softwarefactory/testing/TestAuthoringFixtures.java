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
                        "RED", """
                                import { expect, test } from '@playwright/test';

                                test('adds, edits, and deletes a book through the UI', async ({ page }) => {
                                  await page.goto('/');
                                  await page.getByLabel('Title').fill('E2E book');
                                  await page.getByRole('button', { name: 'Add book' }).click();
                                  const record = page.locator('.crud-record').filter({ hasText: 'E2E book' });
                                  await expect(record).toBeVisible();
                                  await record.getByRole('button', { name: /^Edit/ }).click();
                                  await page.getByLabel('Title').fill('Updated E2E book');
                                  await page.getByRole('button', { name: 'Save changes' }).click();
                                  page.once('dialog', (dialog) => dialog.accept());
                                  await page.locator('.crud-record').filter({ hasText: 'Updated E2E book' })
                                    .getByRole('button', { name: /^Delete/ }).click();
                                });

                                test('rejects an empty required book title', async ({ page }) => {
                                  await page.goto('/');
                                  await page.getByRole('button', { name: 'Add book' }).click();
                                  await expect(page.getByLabel('Title')).toHaveAttribute('aria-invalid', 'true');
                                  await expect(page.locator('.crud-record')).toHaveCount(0);
                                });

                                test('keeps multiple books consistent during a complex edit and delete journey', async ({ page }) => {
                                  await page.goto('/');
                                  const records = page.locator('.crud-record');
                                  await page.getByLabel('Title').fill('First E2E book');
                                  await page.getByRole('button', { name: 'Add book' }).click();
                                  await expect(records).toHaveCount(1);
                                  await page.getByLabel('Title').fill('Second E2E book');
                                  await page.getByRole('button', { name: 'Add book' }).click();
                                  await expect(records).toHaveCount(2);
                                  page.once('dialog', (dialog) => dialog.accept());
                                  await records.first().getByRole('button', { name: /^Delete/ }).click();
                                  await expect(records).toHaveCount(1);
                                });
                                """));
        return new TestAuthoringManifest("1.0", "1.0", criteria, tests);
    }
}
