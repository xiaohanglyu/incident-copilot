import { defineConfig, devices } from '@playwright/test'

// Runs against real services that e2e-live/run.mjs starts (npm run test:live). Vite runs
// on port 5173 because Keycloak returns the browser there after sign-in.
const backendUrl = process.env.LIVE_BACKEND_URL
if (!backendUrl || !process.env.KEYCLOAK_TEST_USER_PASSWORD) {
  throw new Error('Run the live suite with `npm run test:live`: it starts the services and sets the credentials.')
}

const chromium = devices['Desktop Chrome']
const phone = { ...chromium, isMobile: true, hasTouch: true, deviceScaleFactor: 2 }
const isCi = !!process.env.CI

export default defineConfig({
  testDir: './e2e-live',
  // Vitest runs the *.test.mjs files in this folder.
  testMatch: '**/*.spec.ts',
  // The tests share accounts in one database, so they run one at a time.
  workers: 1,
  forbidOnly: isCi,
  timeout: 60_000,
  reporter: [['list'], ['json', { outputFile: process.env.LIVE_RESULTS_FILE ?? 'test-results/live-results.json' }]],
  use: {
    baseURL: 'http://localhost:5173',
    // Traces hold passwords, cookies and responses. Keep them locally only.
    trace: isCi ? 'off' : 'retain-on-failure',
  },
  projects: [
    { name: 'phone-360', use: { ...phone, viewport: { width: 360, height: 800 } } },
    { name: 'phone-390', use: { ...phone, viewport: { width: 390, height: 844 } } },
    { name: 'desktop-1280', use: { ...chromium, viewport: { width: 1280, height: 800 } } },
  ],
  webServer: {
    command: 'npx vite --port 5173 --strictPort',
    url: 'http://localhost:5173',
    env: { BACKEND_URL: backendUrl },
    reuseExistingServer: false,
  },
})
