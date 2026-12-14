import { expect } from '@playwright/test';

export async function startRequirementsConversation(page, prompt) {
  await page.goto('/');
  await page.getByLabel('Your app idea').fill(prompt);
  await page.getByRole('button', { name: /start conversation/i }).click();
  await expect(page.getByLabel('Your reply')).toBeVisible({ timeout: 240_000 });
}

export async function answerOpenQuestions(page, guidance) {
  const openQuestions = page.getByLabel('Open questions', { exact: true });
  await expect(openQuestions).toBeVisible({ timeout: 60_000 });
  for (let turn = 0; turn < 6; turn += 1) {
    const questions = (await openQuestions.inputValue()).split('\n').map((item) => item.trim()).filter(Boolean);
    if (!questions.length) return;
    await sendUserMessage(page, `${guidance}\n\nAnswers to the current questions:\n${questions.map((question) => `- ${question}: ${guidance}`).join('\n')}`);
  }
  expect((await openQuestions.inputValue()).trim(), 'Requirement gathering should resolve open questions before confirmation.').toBe('');
}

export async function sendUserMessage(page, message) {
  const transcript = page.getByRole('log', { name: 'Conversation transcript' });
  const userMessages = transcript.locator('.message.user');
  const count = await userMessages.count();
  const alert = page.getByRole('alert');
  for (let attempt = 1; attempt <= 3; attempt += 1) {
    await page.getByLabel('Your reply').fill(message);
    await page.getByRole('button', { name: 'Send', exact: true }).click();
    await Promise.race([
      expect(userMessages).toHaveCount(count + 1, { timeout: 240_000 }).catch(() => undefined),
      alert.waitFor({ state: 'visible', timeout: 240_000 }).catch(() => undefined),
    ]);
    if (await userMessages.count() === count + 1) {
      await expect(userMessages.nth(count)).toContainText(message);
      return;
    }
    const error = await alert.innerText().catch(() => '');
    expect(error, 'A failed model response should explain that the message was not saved.').toContain('Your message was not saved');
    if (attempt === 3) throw new Error(`Requirement-gatherer failed to accept a reply: ${error}`);
  }
}

export async function expectConfirmedDraft(page, expectedValues, correctionMessage) {
  const summary = page.getByLabel('Final requirements snapshot');
  await expect(summary).toBeVisible();
  for (let turn = 0; turn <= 3; turn += 1) {
    const text = (await summary.innerText()).toLowerCase();
    const missing = expectedValues.filter((value) => value instanceof RegExp
      ? !value.test(text)
      : !text.includes(value.toLowerCase()));
    if (!missing.length) break;
    if (!correctionMessage || turn === 3) {
      throw new Error(`The requirements snapshot omitted ${missing.map(String).join(', ')} after ${turn} correction turns:\n${text}`);
    }
    await sendUserMessage(page, `${correctionMessage}\n\nPlease revise the structured requirements summary to explicitly preserve every detail above. In particular, include the missing constraints in the confirmed snapshot.`);
  }
  if (correctionMessage) {
    await answerOpenQuestions(page, `${correctionMessage}\n\nNo additional requirements or screens are needed. Treat the details above as complete and use only the explicit defaults already stated.`);
  }
  const text = (await summary.innerText()).toLowerCase();
  for (const value of expectedValues) {
    if (value instanceof RegExp) expect(text).toMatch(value);
    else expect(text).toContain(value.toLowerCase());
  }
  expect((await page.getByLabel('Open questions', { exact: true }).inputValue()).trim()).toBe('');
}

export async function updateDraftField(page, label, value) {
  await updateDraftFields(page, { [label]: value });
}

export async function updateDraftFields(page, values) {
  for (const [label, value] of Object.entries(values)) {
    await page.getByLabel(label, { exact: true }).fill(value);
  }
  await page.getByRole('button', { name: 'Save draft', exact: true }).click();
  await expect(page.locator('.notice')).toContainText('Draft saved.');
  for (const [label, value] of Object.entries(values)) {
    await expect(page.getByLabel(label, { exact: true })).toHaveValue(value);
  }
}

export async function submitConfirmedRequirements(page) {
  const button = page.getByRole('button', { name: 'Confirm requirements and start generation' });
  await expect(button).toBeEnabled();
  await button.click();
  await expect(page.locator('.run-status')).toBeVisible({ timeout: 60_000 });
  const runId = await page.evaluate(() => localStorage.getItem('factory-run'));
  expect(runId).toBeTruthy();
  return runId;
}

export async function waitForCompletedRun(request, apiURL, runId, timeoutMs = 55 * 60 * 1000) {
  const run = await waitForTerminalRun(request, apiURL, runId, timeoutMs);
  expect(run.run.status, `Run ${runId} must complete rather than stop at pre-flight.`).toBe('COMPLETED');
  expect(run.preflightReport?.decision, `Run ${runId} must have an inspectable pre-flight approval.`).toBe('READY');
  const preflightStage = (run.stages || []).find((stage) => stage.stage === 'PREFLIGHT');
  expect(preflightStage?.status, `Run ${runId} must complete pre-flight before planning.`).toBe('COMPLETED');
  const findings = run.preflightReport.findings || [];
  expect(findings.every((finding) => finding.status === 'SUPPORTED'),
    `Every pre-flight finding must be supported for run ${runId}.`).toBe(true);
  expect(findings.every((finding) => Array.isArray(finding.evidence) && finding.evidence.length > 0),
    `Every READY finding must include plan or catalog evidence for run ${runId}.`).toBe(true);
  expect(new Set(findings.map((finding) => finding.requirementId)).size, 'Pre-flight findings must not duplicate requirement IDs.')
    .toBe(findings.length);
  return run;
}

export async function waitForNotDeliverableRun(request, apiURL, runId, timeoutMs = 5 * 60 * 1000) {
  const run = await waitForTerminalRun(request, apiURL, runId, timeoutMs);
  expect(run.run.status, `Run ${runId} should be rejected by pre-flight.`).toBe('NOT_DELIVERABLE');
  expect(run.preflightReport?.decision, `Run ${runId} should retain its pre-flight rejection report.`).toBe('NOT_DELIVERABLE');
  return run;
}

async function waitForTerminalRun(request, apiURL, runId, timeoutMs) {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    const response = await request.get(`${apiURL}/api/runs/${runId}`);
    expect(response.ok(), `Run ${runId} detail request failed with HTTP ${response.status()}`).toBeTruthy();
    const run = await response.json();
    if (run.run.status === 'FAILED') {
      const failedStage = (run.stages || []).find((stage) => stage.status === 'FAILED');
      throw new Error(`Run ${runId} failed at ${run.run.current_stage}: ${failedStage?.error_summary || run.run.error_summary}`);
    }
    if (['COMPLETED', 'NOT_DELIVERABLE'].includes(run.run.status)) return run;
    await new Promise((resolve) => setTimeout(resolve, 5_000));
  }
  throw new Error(`Timed out waiting for generation run ${runId}.`);
}
