import { expect, test } from '@playwright/test';
import { supportedFigures } from './fixtures/figure-catalog.js';
import {
  expectConfirmedDraft,
  sendUserMessage,
  startRequirementsConversation,
  submitConfirmedRequirements,
  updateDraftFields,
  waitForCompletedRun,
} from './support/factory-flow.js';
import { seedGeneratedCollection, startGeneratedApp } from './support/generated-app.js';

test.use({ launchOptions: { args: ['--enable-webgl', '--ignore-gpu-blocklist', '--use-gl=angle', '--use-angle=swiftshader'] } });

const factoryApiURL = process.env.FACTORY_E2E_API_URL || 'http://127.0.0.1:8080';

test('full app creation: Critter Parade selector with a real animated Three.js figure', async ({ page, request }) => {
  test.setTimeout(2 * 60 * 60 * 1000);

  const prompt = 'Build Critter Parade, a playful single-page web toy for one Viewer. Show a selector with buttons for supported figures supplied by the backend: Horse, Dog, and Cat. When the user selects one, show that selected stylized 3D figure walking all over the screen continuously. Keep the selector usable while it walks. A Clear button stops the walk and removes the figure. Use Three.js with locally created geometry; no login, external assets, or network services.';
  const clarification = 'Keep exactly one page named Figure Selector. Infer one SupportedFigure entity with exactly one required string field named name. The backend collection GET supplies exactly Horse, Dog, and Cat. The page has one accessible button per returned name; selecting a button renders that figure as an animated, locally modeled Three.js figure that continuously roams across the whole viewport behind the controls. Keep the selection buttons usable. A visible Clear button immediately stops and removes the 3D figure and returns to the no-figure-selected state. Do not add CRUD controls, detail pages, extra data fields, persistence of selection, external models, image downloads, or network services. Use simple, playful visual styling and responsive controls.';

  const health = await request.get(`${factoryApiURL}/api/requirements/00000000-0000-0000-0000-000000000000`);
  expect(health.status(), 'The real factory API must be available.').toBe(404);
  await startRequirementsConversation(page, prompt);
  await sendUserMessage(page, clarification);
  await expectConfirmedDraft(page, [
    'Critter Parade', 'Figure Selector', 'supportedfigure', 'name', 'Horse', 'Dog', 'Cat',
    /walk|roam|wander/, 'clear',
  ], clarification);
  await updateDraftFields(page, {
    'Purpose (required)': 'A playful visual toy for one Viewer.',
    Authentication: 'Not required',
    Constraints: [
      'Exactly one Figure Selector page with no CRUD controls or detail pages.',
      'The backend collection GET supplies exactly Horse, Dog, and Cat as supported figures.',
      'Selecting a figure shows locally authored Three.js geometry walking continuously across the full viewport.',
      'Selection controls stay usable above the pointer-transparent 3D scene.',
      'Clear immediately stops and removes the figure and returns to the no-figure-selected state.',
      'No login, external models, downloaded images, external services, or network calls.',
    ].join('\n'),
    Assumptions: [
      'A low-poly, stylized local geometry representation is acceptable for each supported figure.',
      'The chosen figure is temporary and is cleared when the user presses Clear or reloads the app.',
    ].join('\n'),
  });
  await expectConfirmedDraft(page, [
    /authentication\s+not required/, /exactly one figure selector page/, /collection get supplies exactly horse, dog, and cat/,
    /locally authored three\.js geometry/, /continuously across the full viewport/, /controls stay usable/,
    /clear immediately stops and removes/, /no login/, /low-poly/, /temporary/,
  ]);

  const runId = await submitConfirmedRequirements(page);
  const completedRun = await waitForCompletedRun(request, factoryApiURL, runId);
  expect(completedRun.qualityReport.status, `Run ${runId} must pass generated-project quality checks.`).toBe('COMPLETED');
  expect(completedRun.artifact.available).toBe(true);

  const app = await startGeneratedApp(runId);
  try {
    const seeded = await seedGeneratedCollection(request, app, 'SupportedFigure', supportedFigures);
    expect(seeded.records.map((record) => record.name)).toEqual(['Horse', 'Dog', 'Cat']);

    const externalRequests = [];
    page.on('request', (outgoing) => {
      const { hostname } = new URL(outgoing.url());
      if (!['localhost', '127.0.0.1'].includes(hostname)) externalRequests.push(outgoing.url());
    });
    await page.goto(app.uiURL);
    await expect(page.getByRole('heading', { name: 'Critter Parade' })).toBeVisible();
    const choices = page.getByRole('group', { name: /supported figures/i });
    await expect(choices.getByRole('button')).toHaveText(['Horse', 'Dog', 'Cat']);
    await expect(page.getByRole('button')).toHaveText(['Horse', 'Dog', 'Cat', 'Clear']);
    await expect(page.getByRole('textbox')).toHaveCount(0);
    await expect(page.getByRole('button', { name: /^clear$/i })).toBeVisible();
    await expect(page.locator('canvas')).toHaveCount(0);

    await page.getByRole('button', { name: /choose cat/i }).click();
    const canvas = page.locator('canvas');
    await expect(canvas).toHaveCount(1, { timeout: 30_000 });
    await expect(page.getByText(/cat.*(walking|wandering|roaming|selected)/i)).toBeVisible();
    const bounds = await canvas.boundingBox();
    const viewport = page.viewportSize();
    expect(bounds).toMatchObject({ x: 0, y: 0, width: viewport.width, height: viewport.height });
    const canAnimate = await canvas.evaluate(async (element) => {
      const renderer = element.getContext('webgl2') || element.getContext('webgl');
      if (!renderer) return false;
      const before = element.toDataURL();
      await new Promise((resolve) => setTimeout(resolve, 900));
      return element.toDataURL() !== before;
    });
    expect(canAnimate, 'The selected Three.js figure must render changing frames in a WebGL canvas.').toBe(true);

    await page.getByRole('button', { name: /choose horse/i }).click();
    await expect(page.getByRole('status')).toHaveText('Horse is walking around the screen.');
    await expect(canvas).toHaveCount(1);

    await page.getByRole('button', { name: /^clear$/i }).click();
    await expect(canvas).toHaveCount(0);
    await expect(page.getByRole('status')).toHaveText('Choose a figure to start its walk.');
    await expect(choices.getByRole('button')).toHaveText(['Horse', 'Dog', 'Cat']);
    expect(externalRequests, 'The generated figure experience should use only local code and assets.').toEqual([]);
  } finally {
    await app.stop();
  }
});

