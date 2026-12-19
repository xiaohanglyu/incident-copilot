import { defineConfig, devices } from '@playwright/test'

// Two dev servers: one whose backend is down, and one in front of a small test backend.
export const STOPPED_BACKEND_APP = 'http://localhost:5174'
export const TEST_BACKEND_APP = 'http://localhost:5175'
const TEST_BACKEND_PORT = 18091

const chromium = devices['Desktop Chrome']
const phone = { ...chromium, isMobile: true, hasTouch: true, deviceScaleFactor: 2 }

export default defineConfig({
  testDir: './e2e',
  fullyParallel: true,
  forbidOnly: !!process.env.CI,
  reporter: process.env.CI ? 'github' : 'list',
  use: { baseURL: STOPPED_BACKEND_APP, trace: 'retain-on-failure' },
  projects: [
    { name: 'phone-360', use: { ...phone, viewport: { width: 360, height: 800 } } },
    { name: 'phone-390', use: { ...phone, viewport: { width: 390, height: 844 } } },
    { name: 'desktop-1280', use: { ...chromium, viewport: { width: 1280, height: 800 } } },
  ],
  webServer: [
    {
      command: 'node e2e/test-backend.mjs',
      url: `http://localhost:${TEST_BACKEND_PORT}/health`,
      env: { TEST_BACKEND_PORT: String(TEST_BACKEND_PORT) },
      reuseExistingServer: false,
    },
    {
      // Nothing listens on port 1, so every proxied request would fail.
      command: 'npx vite --port 5174 --strictPort --bypass-lock',
      url: STOPPED_BACKEND_APP,
      env: { BACKEND_URL: 'http://localhost:1' },
      reuseExistingServer: false,
    },
    {
      command: 'npx vite --port 5175 --strictPort --bypass-lock',
      url: TEST_BACKEND_APP,
      env: { BACKEND_URL: `http://localhost:${TEST_BACKEND_PORT}` },
      reuseExistingServer: false,
    },
  ],
})
