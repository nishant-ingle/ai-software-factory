import { test, expect } from '@playwright/test';
import { execFileSync } from 'node:child_process';
import { writeFile } from 'node:fs/promises';
import { join } from 'node:path';
import { tmpdir } from 'node:os';

const apiURL = process.env.FACTORY_E2E_API_URL || 'http://127.0.0.1:8080';

test('user resumes a requirements chat after reload and keeps its clarified draft', async ({ page }) => {
  test.setTimeout(60 * 60 * 1000);

  await page.goto('/');
  const prompt = 'Build a personal book tracking web app for one reader. Store each Book with title (string), author (string), and readAt (date, optional). Support list, add, view, edit, and delete. Use a local database and no login.';
  await startConversation(page, prompt);

  const sessionId = await page.evaluate(() => localStorage.getItem('factory-session'));
  expect(sessionId).toBeTruthy();
  await expect(page.getByRole('log', { name: 'Conversation transcript' })).toContainText(prompt);

  // Reload while the requirements are still a draft, as when a user returns later.
  await page.reload();
  await expect(page.getByLabel('Your reply')).toBeVisible({ timeout: 240_000 });
  await expect(page.evaluate(() => localStorage.getItem('factory-session'))).resolves.toBe(sessionId);
  await expect(page.getByRole('log', { name: 'Conversation transcript' })).toContainText(prompt);

  const clarification = 'Call it Reading Shelf. Include Book List, Book Details, Add Book, and Edit Book screens. Sort the list by title from A to Z. Keep a simple mobile-friendly web layout. Do not add search, filters, ratings, images, imports, or integrations. Use the simplest sensible defaults for anything unspecified and record them as assumptions.';
  await sendRevision(page, clarification,
    'Use the specified Book fields and CRUD actions. Keep the optional readAt date optional, use title ascending, and include Book List, Book Details, Add Book, and Edit Book screens. Do not add unrequested fields or features.');
  await expect(page.getByLabel('App name')).toHaveValue('Reading Shelf');
  await expectSnapshotToContain(page, ['Book', 'title', 'author', 'readAt', 'optional', 'Book List']);
  await expect(page.getByRole('log', { name: 'Conversation transcript' })).toContainText(clarification);
  const confirmedSessionId = await page.evaluate(() => localStorage.getItem('factory-session'));
  await expect(page.getByRole('button', { name: 'Confirm requirements and start generation' })).toBeEnabled();

  // The clarified draft survives another reload and is ready for an explicit confirmation.
  await page.reload();
  await expect(page.getByLabel('Your reply')).toBeVisible({ timeout: 240_000 });
  await expect(page.getByLabel('App name')).toHaveValue('Reading Shelf');
  await expectSnapshotToContain(page, ['Book', 'title', 'author', 'readAt', 'optional', 'Book List']);
  await expect(page.getByLabel('Open questions', { exact: true })).toHaveValue('');
  await expect(page.getByRole('button', { name: 'Confirm requirements and start generation' })).toBeEnabled();
  await expect(page.evaluate(() => localStorage.getItem('factory-session'))).resolves.toBe(confirmedSessionId);
  expect(await page.evaluate(() => localStorage.getItem('factory-run'))).toBeNull();
});

test('user creates a water app, revises it into a garage app, then refines it again', async ({ page, request }) => {
  test.setTimeout(2 * 60 * 60 * 1000);

  const apiHealth = await request.get(`${apiURL}/api/requirements/00000000-0000-0000-0000-000000000000`);
  expect(apiHealth.status(), 'Factory API should respond; this unused session must be 404.').toBe(404);

  await page.goto('/');
  const initialPrompt = 'Build a water intake tracking app for one person. Store each drink as an Intake with amountMl (integer), consumedAt (datetime), and note (string). I need to list, add, view, edit, and delete drinks. Use a local database. No login, reminders, external integrations, or scheduled jobs.';
  await startConversation(page, initialPrompt);
  await expect(page.getByLabel('Open questions', { exact: true })).toBeVisible({ timeout: 30_000 });
  await resolveOpenQuestions(page,
    'Call it Water Intake Tracker. It helps one person track daily hydration. Make it a web app for desktop and mobile browsers, not a native app. Add an intake with amountMl, consumedAt in the user’s local timezone, and an optional note with no extra length or content restrictions. Use a simple chronological list sorted newest first, with no filters, charts, settings, or database limits. Include Home, Intake List, Add/Edit Intake, and View Intake screens. Keep the requested CRUD actions and no login. Delete an intake immediately without a confirmation dialog. For any preference I have not specified, use the simplest sensible default and record it as an assumption; do not add optional features.');
  await expectSnapshotToContain(page, ['Intake', 'amountMl', 'consumedAt', 'note', 'optional']);
  const sessions = [await page.evaluate(() => localStorage.getItem('factory-session'))];
  const runIds = [await confirmAndGetRunId(page)];

  // Revision 1: change the confirmed water app into a garage vehicle manager.
  await createRevision(page, sessions);
  await sendRevision(page,
    'Change this idea into a small garage management app for one local garage. Manage Vehicle records with registrationNumber (string), make (string), model (string), and year (integer). Keep list, add, view, edit, and delete. Remove all water-intake concepts. Use a local database; no login, payments, scheduling, or integrations.',
    'Call it Garage Manager. It helps one local garage keep track of its vehicles. Do not track owners or add fields beyond the specified Vehicle fields. Use straightforward create, view, edit, and delete forms, and sort the simple list by registrationNumber. No special settings, filters, charts, or storage limits; one local database and no login. For any preference I have not specified, use the simplest sensible default and record it as an assumption; do not add optional features.');
  await expectSnapshotToContain(page, ['Vehicle', 'registrationNumber', 'make', 'model', 'year']);
  runIds.push(await confirmAndGetRunId(page));

  // Revision 2: refine the vehicle data model through another user/gatherer turn.
  await createRevision(page, sessions);
  await sendRevision(page,
    'Keep the garage app. Add color (string) and odometerKm (integer) to every Vehicle record, and include both fields in the create and edit forms. Do not add scheduling or external services.',
    'Keep the name Garage Manager and the purpose of helping one local garage track vehicles. Include color and odometerKm on every Vehicle and in its create and edit forms; do not add an owner field. Sort the simple list by registrationNumber and keep the CRUD actions. For any preference I have not specified, use the simplest sensible default and record it as an assumption; do not add optional features.');
  await expectSnapshotToContain(page, ['Vehicle', 'registrationNumber', 'color', 'odometerKm']);
  runIds.push(await confirmAndGetRunId(page));

  expect(new Set(sessions).size).toBe(3);
  expect(new Set(runIds).size).toBe(3);
  const completedRuns = await waitForRuns(request, runIds);

  // Each confirmed revision owns an independent generated project archive.
  for (const runId of runIds) await assertProjectArchive(request, runId, completedRuns.get(runId));

  await page.reload();
  await expect(page.locator('.run-status')).toHaveText('COMPLETED', { timeout: 30_000 });
  await expect(page.getByRole('link', { name: 'Download generated project (.zip)' })).toBeVisible();
  const [download] = await Promise.all([
    page.waitForEvent('download'),
    page.getByRole('link', { name: 'Download generated project (.zip)' }).click(),
  ]);
  expect(await download.path()).toBeTruthy();
});

const appJourneys = [
  ['Reading Shelf', 'Book', 'title (string), author (string), and readAt (date, optional)', 'track books read'],
  ['Plant Notes', 'Plant', 'name (string), species (string), location (string), and wateredOn (date)', 'track houseplants'],
  ['Recipe Box', 'Recipe', 'name (string), ingredients (string), instructions (string), and prepMinutes (integer)', 'save home recipes'],
  ['Pantry List', 'PantryItem', 'name (string), quantity (integer), and expiresOn (date, optional)', 'track pantry items'],
  ['Pet Records', 'Pet', 'name (string), species (string), birthDate (date, optional), and notes (string)', 'keep household pet records'],
  ['Workout Log', 'Workout', 'activity (string), durationMinutes (integer), and completedOn (date)', 'record personal workouts'],
  ['Class Planner', 'Assignment', 'title (string), course (string), dueOn (date), and completed (boolean)', 'track class assignments'],
  ['Home Library', 'LibraryBook', 'title (string), author (string), and shelf (string)', 'catalog books at home'],
  ['Expense Notes', 'Expense', 'description (string), amountCents (integer), and spentOn (date)', 'track household expenses'],
  ['Garden Journal', 'GardenEntry', 'title (string), plantName (string), recordedOn (date), and notes (string)', 'record garden observations'],
  ['Music Collection', 'Album', 'title (string), artist (string), releaseYear (integer), and genre (string)', 'catalog a personal music collection'],
  ['Volunteer Roster', 'Volunteer', 'name (string), email (string), and joinedOn (date)', 'keep a small volunteer group roster'],
];

for (const [appName, entity, fields, purpose] of appJourneys) {
  test(`full app creation: ${appName}`, async ({ page, request }) => {
    test.setTimeout(60 * 60 * 1000);
    const health = await request.get(`${apiURL}/api/requirements/00000000-0000-0000-0000-000000000000`);
    expect(health.status(), 'Factory API should respond before creating an app.').toBe(404);

    await page.goto('/');
    const prompt = `Build ${appName}, a simple web app for one person to ${purpose}. Store each ${entity} with ${fields}. Support list, add, view, edit, and delete. Use a local database, no login, no external integrations, and no scheduled jobs.`;
    await startConversation(page, prompt);
    await resolveOpenQuestions(page,
      `Call it ${appName}. Manage only ${entity} records with these fields: ${fields}. Include list, add, view, edit, and delete screens. Use simple defaults, do not add fields or optional features, and record any unspecified preferences as assumptions.`);
    await expectSnapshotToContain(page, [entity, fields.split(' (')[0]]);

    const runId = await confirmAndGetRunId(page);
    const runs = await waitForRuns(request, [runId]);
    await assertProjectArchive(request, runId, runs.get(runId));
    await expect(page.locator('.run-status')).toHaveText('COMPLETED', { timeout: 30_000 });
    await expect(page.getByRole('link', { name: 'Download generated project (.zip)' })).toBeVisible();
    const [download] = await Promise.all([
      page.waitForEvent('download'),
      page.getByRole('link', { name: 'Download generated project (.zip)' }).click(),
    ]);
    expect(await download.path()).toBeTruthy();
  });
}

async function resolveOpenQuestions(page, answer) {
  const openQuestions = page.getByLabel('Open questions', { exact: true });
  await expect(openQuestions, 'The draft must expose open questions as an accessible field.')
    .toBeVisible({ timeout: 60_000 });
  for (let turn = 0; turn < 6; turn += 1) {
    const questions = splitLines(await openQuestions.inputValue());
    if (questions.length === 0) return;
    await sendUserMessage(page, answerWithSpecificChoices(answer, questions));
  }
  expect(splitLines(await openQuestions.inputValue()),
    'Requirement-gatherer must resolve open questions before confirmation.').toEqual([]);
}

function answerWithSpecificChoices(answer, questions) {
  const answers = questions.map((question) => {
    const text = question.toLowerCase();
    if (/sort|order|ascending|descending|newest|oldest|chronological/.test(text)) {
      return `For “${question}”: sort newest first (descending).`;
    }
    if (/delete|remove|confirmation|confirm/.test(text)) {
      return `For “${question}”: remove the record immediately, without a confirmation dialog.`;
    }
    if (/edit|editable|field/.test(text)) {
      return `For “${question}”: only the fields already listed in the requirements are editable.`;
    }
    if (/filter|search|chart|report/.test(text)) {
      return `For “${question}”: do not add filters, search, charts, or reports.`;
    }
    return `For “${question}”: use the simplest sensible default and record it as an assumption.`;
  });
  return `${answer}\n\nSpecific answers to your open questions:\n${answers.join('\n')}`;
}

async function waitForGathererReply(page) {
  const reply = page.getByLabel('Your reply');
  const alert = page.getByRole('alert');
  await Promise.race([
    expect(reply).toBeVisible({ timeout: 240_000 }),
    alert.waitFor({ state: 'visible', timeout: 240_000 }).then(async () => {
      throw new Error(`Requirement-gatherer failed to start the conversation: ${await alert.innerText()}`);
    }),
  ]);
}

async function startConversation(page, prompt) {
  const idea = page.getByLabel('Your app idea');
  await idea.fill(prompt);
  for (let attempt = 1; attempt <= 3; attempt += 1) {
    await page.getByRole('button', { name: /start conversation/i }).click();
    try {
      await waitForGathererReply(page);
      return;
    } catch (error) {
      const message = await page.getByRole('alert').innerText().catch(() => '');
      if (attempt === 3 || !message.includes('Your message was not saved')) throw error;
      await expect(idea).toBeVisible();
      await expect(page.getByRole('button', { name: /start conversation/i })).toBeEnabled();
    }
  }
}

async function sendRevision(page, prompt, answer) {
  await sendUserMessage(page, prompt);
  await resolveOpenQuestions(page, answer);
}

async function sendUserMessage(page, message) {
  const transcript = page.getByRole('log', { name: 'Conversation transcript' });
  const userMessages = transcript.locator('.message.user');
  const previousCount = await userMessages.count();
  const sendButton = page.getByRole('button', { name: 'Send', exact: true });
  const alert = page.getByRole('alert');
  for (let attempt = 1; attempt <= 3; attempt += 1) {
    await page.getByLabel('Your reply').fill(message);
    await expect(sendButton, 'The chat reply must be enabled after entering an answer.').toBeEnabled();
    await sendButton.click();
    if (attempt > 1) await expect(alert).toBeHidden({ timeout: 5_000 });
    await Promise.race([
      expect(userMessages).toHaveCount(previousCount + 1, { timeout: 240_000 }).catch(() => undefined),
      alert.waitFor({ state: 'visible', timeout: 240_000 }).catch(() => undefined),
    ]);
    if (await userMessages.count() === previousCount + 1) {
      await expect(userMessages.nth(previousCount)).toContainText(message);
      return;
    }
    const error = await alert.innerText().catch(() => '');
    expect(error, 'A failed model response must explain that the reply was not saved.').toContain('Your message was not saved');
    if (attempt === 3) throw new Error(`Requirement-gatherer failed to accept a reply after ${attempt} attempts: ${error}`);
  }
}

async function createRevision(page, sessions) {
  const oldSession = await page.evaluate(() => localStorage.getItem('factory-session'));
  await page.getByRole('button', { name: 'Create a revision' }).click();
  await expect(page.getByText('New draft created from the confirmed requirements.')).toBeVisible();
  const nextSession = await page.evaluate(() => localStorage.getItem('factory-session'));
  expect(nextSession).toBeTruthy();
  expect(nextSession).not.toBe(oldSession);
  sessions.push(nextSession);
}

async function expectSnapshotToContain(page, expectedValues) {
  const summary = await page.getByLabel('Final requirements snapshot').innerText();
  for (const value of expectedValues) expect(summary.toLowerCase()).toContain(value.toLowerCase());
  expect(splitLines(await page.getByLabel('Open questions', { exact: true }).inputValue())).toEqual([]);
}

async function confirmAndGetRunId(page) {
  await expect(page.getByRole('button', { name: 'Confirm requirements and start generation' })).toBeEnabled();
  await page.getByRole('button', { name: 'Confirm requirements and start generation' }).click();
  await expect(page.locator('.run-status')).toBeVisible({ timeout: 30_000 });
  const runId = await page.evaluate(() => localStorage.getItem('factory-run'));
  expect(runId).toBeTruthy();
  return runId;
}

async function waitForRuns(request, runIds) {
  const completed = new Map();
  const deadline = Date.now() + 55 * 60 * 1000;
  while (Date.now() < deadline) {
    let allCompleted = true;
    for (const runId of runIds) {
      const response = await request.get(`${apiURL}/api/runs/${runId}`);
      expect(response.ok(), `Run ${runId} detail request failed with HTTP ${response.status()}`).toBeTruthy();
      const run = await response.json();
      if (run.run.status === 'FAILED') {
        const failedStage = (run.stages || []).find((stage) => stage.status === 'FAILED');
        throw new Error(`Run ${runId} failed at ${run.run.current_stage}: ${failedStage?.error_summary || run.run.error_summary}`);
      }
      if (run.run.status !== 'COMPLETED') allCompleted = false;
      else completed.set(runId, run);
    }
    if (allCompleted) return completed;
    await new Promise((resolve) => setTimeout(resolve, 5_000));
  }
  throw new Error(`Timed out waiting for runs: ${runIds.join(', ')}`);
}

async function assertProjectArchive(request, runId, run) {
  expect(run.run.status).toBe('COMPLETED');
  expect(run.qualityReport.status).toBe('COMPLETED');
  expect(run.artifact.available).toBe(true);
  const response = await request.get(`${apiURL}/api/runs/${runId}/project.zip`);
  expect(response.ok(), `ZIP download for run ${runId} failed with HTTP ${response.status()}`).toBeTruthy();
  const archivePath = join(tmpdir(), `factory-e2e-${runId}.zip`);
  await writeFile(archivePath, await response.body());
  const archiveListing = execFileSync('unzip', ['-l', archivePath], { encoding: 'utf8' });
  expect(archiveListing).toContain('README.md');
  expect(archiveListing).toContain('backend/pom.xml');
  expect(archiveListing).toContain('frontend/package.json');
}

function splitLines(value) {
  return value.split('\n').map((item) => item.trim()).filter(Boolean);
}
