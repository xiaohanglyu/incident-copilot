import { defineConfig, devices } from '@playwright/test'

// Runs against the real stack: Keycloak, the backend and the dev server on port 5173,
// started as README.md describes. KEYCLOAK_TEST_USER_PASSWORD must be set.
const chromium = devices['Desktop Chrome']
const phone = { ...chromium, isMobile: true, hasTouch: true, deviceScaleFactor: 2 }

export default defineConfig({
  testDir: './e2e-live',
  // The tests share accounts in one database, so they run one at a time.
  workers: 1,
  forbidOnly: !!process.env.CI,
  reporter: 'list',
  use: { baseURL: 'http://localhost:5173', trace: 'retain-on-failure' },
  projects: [
    { name: 'phone-360', use: { ...phone, viewport: { width: 360, height: 800 } } },
    { name: 'phone-390', use: { ...phone, viewport: { width: 390, height: 844 } } },
    { name: 'desktop-1280', use: { ...chromium, viewport: { width: 1280, height: 800 } } },
  ],
  webServer: {
    command: 'npm run dev',
    url: 'http://localhost:5173',
    reuseExistingServer: true,
  },
})
