import { defineConfig, devices } from '@playwright/test';

export default defineConfig({
  testDir: './e2e',
  fullyParallel: false,
  workers: process.env.CI ? 1 : undefined,
  outputDir: '.factory/app-e2e-results',
  reporter: [['list'], ['json', { outputFile: '.factory/app-e2e-results/report.json' }]],
  use: {
    baseURL: `http://127.0.0.1:${process.env.FACTORY_E2E_FRONTEND_PORT || 5173}`,
    trace: 'retain-on-failure',
    video: 'retain-on-failure',
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }],
  webServer: [
    {
      command: `mkdir -p .factory/app-e2e-results && mvn -f backend/pom.xml spring-boot:run -Dspring-boot.run.arguments=--server.port=${process.env.FACTORY_E2E_BACKEND_PORT || 8080} > .factory/app-e2e-results/backend.log 2>&1`,
      url: `http://127.0.0.1:${process.env.FACTORY_E2E_BACKEND_PORT || 8080}/api/health`,
      reuseExistingServer: false,
      timeout: 120_000,
    },
    {
      command: `mkdir -p .factory/app-e2e-results && npm --prefix frontend run dev -- --host 127.0.0.1 --port ${process.env.FACTORY_E2E_FRONTEND_PORT || 5173} > .factory/app-e2e-results/frontend.log 2>&1`,
      url: `http://127.0.0.1:${process.env.FACTORY_E2E_FRONTEND_PORT || 5173}`,
      reuseExistingServer: false,
      timeout: 120_000,
    },
  ],
});
