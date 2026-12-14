import { expect, test } from '@playwright/test';
import { existsSync } from 'node:fs';
import { readFile } from 'node:fs/promises';
import {
  expectConfirmedDraft,
  sendUserMessage,
  startRequirementsConversation,
  submitConfirmedRequirements,
  updateDraftFields,
  waitForCompletedRun,
  waitForNotDeliverableRun,
} from './support/factory-flow.js';
import { generatedProjectPath, startGeneratedApp } from './support/generated-app.js';

const factoryApiURL = process.env.FACTORY_E2E_API_URL || 'http://127.0.0.1:8080';

test('simple CRUD request passes pre-flight, builds, and works in the generated app', async ({ page, request }) => {
  test.setTimeout(2 * 60 * 60 * 1000);

  const prompt = 'Build Reading Shelf, a simple web app for one person to keep track of books. Store each Book with title (string), author (string), and finishedOn (date, optional). Support list, add, edit, and delete. Use a local database, no login, no external services, and no scheduled jobs.';
  const clarification = 'Call it Reading Shelf. Keep one Book collection with exactly title (string), author (string), and optional finishedOn (date). Use a simple list and a form to add or edit books, with delete controls. This is a local web app for one person. Do not add search, ratings, covers, imports, integrations, or other fields. Use sensible defaults for anything unspecified.';

  await expectFactoryApi(request);
  await startRequirementsConversation(page, prompt);
  await sendUserMessage(page, clarification);
  await expectConfirmedDraft(page, ['Reading Shelf', 'Book', 'title', 'author', 'finishedOn', /optional/], clarification);
  await updateDraftFields(page, {
    'Purpose (required)': 'Keep a small personal list of books and whether they are finished.',
    'Users / roles': 'One person. No shared accounts or roles.',
    Features: 'List, add, edit, and delete Book records.',
    Screens: 'One simple Books page with a list and add/edit form.',
    Authentication: 'Not required.',
    Constraints: 'Local database. No login, external services, scheduled jobs, search, ratings, or imports.',
    Assumptions: 'A responsive browser-based web app is sufficient. Keep the interface simple.',
  });
  await expectConfirmedDraft(page, ['One simple Books page', 'local database', /no login/]);

  const runId = await submitConfirmedRequirements(page);
  const run = await waitForCompletedRun(request, factoryApiURL, runId);
  expect(run.qualityReport.status, `Run ${runId} must pass generated-project checks.`).toBe('COMPLETED');
  expect(run.artifact.available).toBe(true);
  expect(run.preflightReport.findings.every((finding) => finding.status === 'SUPPORTED')).toBe(true);

  const app = await startGeneratedApp(runId);
  try {
    const plan = JSON.parse(await readFile(`${app.projectRoot}/.factory/plan.json`, 'utf8'));
    const book = plan.entities.find((entity) => entity.name.toLowerCase() === 'book');
    expect(book, 'The planner should infer the confirmed Book entity.').toBeTruthy();

    await page.goto(app.uiURL);
    await expect(page.getByRole('heading', { name: 'Reading Shelf', level: 1 })).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Books', level: 2 })).toHaveCount(2);
    await expect(page.getByRole('button', { name: /add book/i })).toBeVisible();

    const records = page.locator('.crud-record');
    await page.getByLabel('Title').fill('The Pragmatic Programmer');
    await page.getByLabel('Author').fill('Andrew Hunt and David Thomas');
    await page.getByLabel('Finished On').fill('2026-12-01');
    await page.getByRole('button', { name: /^Add book$/i }).click();
    await expect(records).toHaveCount(1);
    await expect(page.getByRole('heading', { name: 'The Pragmatic Programmer' })).toBeVisible();

    await page.getByRole('button', { name: 'Edit The Pragmatic Programmer' }).click();
    await expect(page.getByRole('heading', { name: 'Edit Book' })).toBeVisible();
    await page.getByLabel('Title').fill('The Pragmatic Programmer, 20th Anniversary Edition');
    await page.getByRole('button', { name: 'Save changes' }).click();
    await expect(page.getByRole('heading', { name: 'The Pragmatic Programmer, 20th Anniversary Edition' })).toBeVisible();

    await page.getByLabel('Title').fill('Clean Code');
    await page.getByLabel('Author').fill('Robert C. Martin');
    await page.getByRole('button', { name: /^Add book$/i }).click();
    await expect(records).toHaveCount(2);
    const collection = plan.apiOperations.find((operation) => operation.entity === book.name
      && operation.method === 'GET' && !operation.path.includes('{'));
    const persisted = await request.get(`${app.apiURL}${collection.path}`);
    expect(persisted.ok()).toBeTruthy();
    expect(await persisted.json()).toHaveLength(2);
    page.once('dialog', (dialog) => dialog.accept());
    await page.getByRole('button', { name: 'Delete Clean Code' }).click();
    await expect(records).toHaveCount(1);
    await expect(page.getByRole('heading', { name: 'Clean Code' })).toHaveCount(0);
  } finally {
    await app.stop();
  }
});

test('very complex unsupported request is clearly blocked before project setup', async ({ page, request }) => {
  test.setTimeout(30 * 60 * 1000);

  const prompt = 'Build CareBridge Enterprise, a production healthcare marketplace for patients, doctors, and clinics. It needs OAuth login and role-based permissions, multiple isolated clinic tenants, Stripe subscriptions and marketplace checkout, live video consultations through Twilio, real-time chat, medical file uploads stored in S3, SMS and push notifications, scheduled appointment reminders, audio playback for consultation recordings, remote deployment to AWS, and native iOS and Android apps. Include patient, clinician, clinic, appointment, message, payment, and uploaded record management. This is a connected, multi-user service, not a local mockup.';
  const clarification = 'Keep every requested capability: OAuth login with role-based access, isolated multi-tenant clinic data, Stripe subscriptions and marketplace payments, real-time Twilio video and chat, medical file upload and storage in S3, SMS and push notifications, background scheduled reminders, audio playback for consultation recordings, remote deployment to AWS, and native iOS and Android apps. The user roles are patient, clinician, and clinic administrator. The main screens include patient search, clinician profile, booking, consultation, messages, payments, clinic administration, and uploaded medical records. Do not replace external integrations with mocks or omit any feature.';

  await expectFactoryApi(request);
  await startRequirementsConversation(page, prompt);
  await sendUserMessage(page, clarification);
  await expectConfirmedDraft(page, ['CareBridge Enterprise', 'patient', 'clinician', 'clinic', /stripe|payment/, /video|twilio/, /notification|sms/, /native|ios|android/], clarification);
  await updateDraftFields(page, {
    'Purpose (required)': 'Connect patients, clinicians, and clinics through a production healthcare marketplace.',
    'Users / roles': 'Patient, clinician, and clinic administrator with OAuth login and role-based permissions.',
    Features: [
      'OAuth authentication and role-based permissions.',
      'Multi-tenant clinics with isolated data.',
      'Stripe subscriptions and marketplace checkout.',
      'Live video consultations through Twilio and real-time chat.',
      'Medical file upload and storage in Amazon S3.',
      'SMS and push notifications plus background scheduled appointment reminders.',
      'Audio playback for consultation recordings.',
      'Remote deployment to AWS.',
      'Native iOS and Android applications.',
      'Patient, clinician, clinic, appointment, message, payment, and uploaded record management.',
    ].join('\n'),
    Screens: 'Patient search, clinician profile, booking, consultation, messages, payments, clinic administration, and uploaded medical records.',
    Authentication: 'OAuth login with role-based permissions.',
    Constraints: 'Production multi-user healthcare marketplace. Preserve all integrations and native mobile apps; do not substitute mocks or drop requirements.',
    Assumptions: 'This requires live third-party services and deployed native applications, not a local demonstration.',
  });
  await expectConfirmedDraft(page, ['OAuth login', 'multi-tenant clinics', /stripe subscriptions/, /twilio/, /s3/, /scheduled appointment reminders/, /native ios and android/]);

  const runId = await submitConfirmedRequirements(page);
  const run = await waitForNotDeliverableRun(request, factoryApiURL, runId);
  const blockerText = [...(run.preflightReport.blockers || []), ...(run.preflightReport.findings || [])
    .filter((finding) => finding.status !== 'SUPPORTED')
    .map((finding) => `${finding.requirement} ${finding.explanation}`)].join('\n').toLowerCase();
  for (const capability of ['oauth', 'multi-tenant', 'stripe', 'video', 'real-time', 'file upload', 'sms', 'push', 'scheduled', 'audio playback', 'remote deployment', 'native mobile']) {
    expect(blockerText, `Pre-flight should explain why “${capability}” is unsupported.`).toContain(capability);
  }
  expect(run.run.current_stage).toBe('PREFLIGHT');
  expect(run.stages.map((stage) => stage.stage)).toEqual([
    'PREFLIGHT', 'PLAN', 'TEST_AUTHORING', 'WORKSPACE_SETUP', 'BACKEND', 'FRONTEND', 'QUALITY',
  ]);
  expect(run.stages[0].status).toBe('BLOCKED');
  expect(run.stages.slice(1).every((stage) => stage.status === 'PENDING'),
    'No stage after a blocked pre-flight may start.').toBe(true);
  expect(run.artifact.available).toBe(false);
  const { projectRoot } = generatedProjectPath(runId);
  expect(existsSync(projectRoot), 'Blocked pre-flight must not create output-projects/<run-id>.').toBe(false);
  const archive = await request.get(`${factoryApiURL}/api/runs/${runId}/project.zip`);
  expect(archive.status()).toBe(404);

  await expect(page.locator('.run-status')).toHaveText('NOT_DELIVERABLE');
  await expect(page.getByText('Sorry, we can’t build this app with the current setup yet.')).toBeVisible();
  await expect(page.getByRole('region', { name: 'Pre-flight report' })).toContainText(/stripe/i);
  await expect(page.getByRole('link', { name: 'Download generated project (.zip)' })).toHaveCount(0);
});

async function expectFactoryApi(request) {
  const response = await request.get(`${factoryApiURL}/api/requirements/00000000-0000-0000-0000-000000000000`);
  expect(response.status(), 'The real factory API must be available.').toBe(404);
}
