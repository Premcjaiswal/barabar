import { defineConfig } from '@playwright/test'

/**
 * End-to-end tests. They drive the real application in a real browser, so they need the
 * backend running first (see README, "End-to-end test"). The frontend dev server is started
 * here if it is not already running.
 *
 * The browser is whichever of Edge or Chrome is installed (E2E_BROWSER, default "msedge"),
 * so nothing extra has to be downloaded.
 */
export default defineConfig({
  testDir: './e2e',
  timeout: 180_000,
  expect: { timeout: 10_000 },
  fullyParallel: false,
  workers: 1,
  reporter: [['list']],
  use: {
    baseURL: 'http://localhost:5173',
    channel: process.env.E2E_BROWSER ?? 'msedge',
    viewport: { width: 1440, height: 900 },
    // The people this is built for are in India, and "today" on the server is the Indian
    // date. Pinning the browser to it keeps the tests the same on any machine, CI included.
    timezoneId: 'Asia/Kolkata',
    trace: 'retain-on-failure',
  },
  webServer: {
    command: 'npm run dev',
    url: 'http://localhost:5173',
    reuseExistingServer: true,
    timeout: 60_000,
  },
})
