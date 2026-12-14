import { expect, test } from '@playwright/test';
import {
  expectConfirmedDraft,
  sendUserMessage,
  startRequirementsConversation,
  submitConfirmedRequirements,
  updateDraftFields,
  waitForCompletedRun,
} from './support/factory-flow.js';
import { startGeneratedApp } from './support/generated-app.js';

const factoryApiURL = process.env.FACTORY_E2E_API_URL || 'http://127.0.0.1:8080';

test('creates and runs ManuPedia with local top-three cat-breed search', async ({ page, request }) => {
  test.setTimeout(2 * 60 * 60 * 1000);

  const prompt = `Build ManuPedia, a funny self-entertainment app for one Viewer. It has one minimal, Google-like search screen for cat breeds. The existing local catalog contains 50 to 100 CatBreed records with name (string), photo (string), behavior (string), habitat (string), diet (string), nature (string), size (string), and speciality (string). A user describes the cat traits they want; search the loaded descriptions locally and show the three best matching breeds with their photos and all those details. No login, external services, or live data. The catalog is already loaded when the app is created.`;
  const clarification = `Call the app ManuPedia. Keep one search screen and no CRUD management screens. Keep CatBreed with exactly these string fields: name, photo, behavior, habitat, diet, nature, size, speciality. The local catalog has 50 to 100 records before the user opens the app. Match ordinary words and phrases across the local text fields, rank the closest matches, and show at most the top three with photo and every requested detail. This is a local deterministic lookup; do not call an AI service, external API, or internet search. No login.`;

  const health = await request.get(`${factoryApiURL}/api/requirements/00000000-0000-0000-0000-000000000000`);
  expect(health.status(), 'The real factory API must be available.').toBe(404);
  await startRequirementsConversation(page, prompt);
  await sendUserMessage(page, clarification);
  await expectConfirmedDraft(page, [
    'ManuPedia', 'catbreed', 'behavior', 'habitat', 'diet', 'nature', 'speciality',
    'search', /at most three|top three|three best matching/,
  ], clarification);
  await updateDraftFields(page, {
    'Purpose (required)': 'Funny self-entertainment for a single Viewer.',
    Authentication: 'Not required',
    Constraints: [
      'No login required.',
      'A local catalog of 50 to 100 CatBreed records is preloaded before the user opens the app.',
      'Each query uses deterministic local text matching over that catalog and returns at most the three best matches.',
      'No AI services, external APIs, or internet searches are used.',
      'The one search screen shows each breed name, photo, behavior, habitat, diet, nature, size, and speciality.',
    ].join('\n'),
    Assumptions: [
      'The local cat breed catalog is loaded when the app is created.',
      'Each query only looks up the preloaded local catalog.',
      'The app is for my own funny self-entertainment.',
    ].join('\n'),
  });
  await expectConfirmedDraft(page, [
    /self[- ]entertainment/, /authentication\s+not required/, /no login required/, /50\s+to\s+100/, /preloaded before the user opens/,
    /each query uses deterministic local text matching/, /at most the three best matches/,
    /no ai services, external apis, or internet searches/, /one search screen/,
  ]);

  const runId = await submitConfirmedRequirements(page);
  const completedRun = await waitForCompletedRun(request, factoryApiURL, runId);
  expect(completedRun.qualityReport.status, `Run ${runId} must pass generated-project quality checks.`).toBe('COMPLETED');
  expect(completedRun.artifact.available).toBe(true);

  const app = await startGeneratedApp(runId, '/api/cat-breeds');
  try {
    const loaded = await request.get(`${app.apiURL}/api/cat-breeds`);
    expect(loaded.ok()).toBeTruthy();
    const loadedCatalog = await loaded.json();
    expect(loadedCatalog.length).toBeGreaterThanOrEqual(50);
    expect(loadedCatalog.length).toBeLessThanOrEqual(100);
    expect(loadedCatalog.some((breed) => breed.name === 'Maine Coon')).toBeTruthy();
    expect(loadedCatalog.some((breed) => breed.name === 'Norwegian Forest')).toBeTruthy();
    expect(loadedCatalog.some((breed) => breed.name === 'Siberian')).toBeTruthy();
    expect(loadedCatalog.every((breed) => ['name', 'photo', 'behavior', 'habitat', 'diet', 'nature', 'size', 'speciality']
      .every((field) => String(breed[field] ?? '').trim()))).toBeTruthy();

    await page.goto(app.uiURL);
    await expect(page.getByRole('heading', { name: 'ManuPedia' })).toBeVisible();
    const search = page.getByRole('searchbox', { name: 'Describe a cat' });
    await expect(search).toBeVisible();
    await expect(page.getByRole('status')).toContainText('50 breeds ready to explore');
    await search.fill('fluffy gentle affectionate family companion');

    const results = page.getByRole('list', { name: 'Top three cat breed recommendations' });
    await expect(page.getByRole('heading', { name: 'Find your kind of cat' })).toBeVisible();
    await expect(page.getByRole('heading', { name: 'CatBreeds' })).toHaveCount(0);
    await expect(page.getByRole('heading', { name: 'Add CatBreed' })).toHaveCount(0);
    await expect(results.getByRole('listitem')).toHaveCount(3);
    await expect(results.getByRole('heading', { level: 3 })).toHaveText(['Maine Coon', 'Norwegian Forest', 'Siberian']);
    await expect(results.locator('img')).toHaveCount(3);
    await expect.poll(async () => results.locator('img').evaluateAll((images) =>
      images.every((image) => image.complete && image.naturalWidth > 0))).toBe(true);
    await expect(results).toContainText('Behavior:');
    await expect(results).toContainText('Habitat:');
    await expect(results).toContainText('Diet:');
    await expect(results).toContainText('Nature:');
    await expect(results).toContainText('Size:');
    await expect(results).toContainText('Speciality:');
  } finally {
    await app.stop();
  }
});
