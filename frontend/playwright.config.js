import { defineConfig } from '@playwright/test';

const apiURL = process.env.FACTORY_E2E_API_URL || 'http://127.0.0.1:8080';
const apiProxyTarget = process.env.VITE_API_PROXY_TARGET || apiURL;
const alternateUIURL = process.env.FACTORY_E2E_UI_URL;
const baseURL = alternateUIURL || 'http://127.0.0.1:5174';

export default defineConfig({
  testDir: './e2e',
  fullyParallel: false,
  workers: 1,
  timeout: 60 * 60 * 1000,
  expect: { timeout: 15_000 },
  reporter: [['list'], ['html', { outputFolder: 'playwright-report', open: 'never' }]],
  outputDir: 'test-results',
  use: {
    baseURL,
    browserName: 'chromium',
    headless: true,
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
    video: 'on',
  },
  webServer: {
    command: 'npm run dev -- --host 127.0.0.1 --port 5174 --strictPort',
    url: baseURL,
    reuseExistingServer: Boolean(alternateUIURL),
    timeout: 60_000,
    env: { ...process.env, VITE_API_URL: '', VITE_API_PROXY_TARGET: apiProxyTarget },
  },
});
