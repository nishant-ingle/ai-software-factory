import { expect, test } from '@playwright/test';

test('template backend health endpoint is available', async ({ request }) => {
  const response = await request.get('http://127.0.0.1:8080/api/health');
  expect(response.ok()).toBeTruthy();
  await expect(response.json()).resolves.toEqual({ status: 'UP' });
});
