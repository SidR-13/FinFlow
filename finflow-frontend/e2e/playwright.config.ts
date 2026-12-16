import { defineConfig } from '@playwright/test'

// Runs against an app that is already up (./dev.sh). See docs/decisions/0008.
export default defineConfig({
  testDir: '.',
  outputDir: './results/traces',
  workers: 1,
  retries: 0,
  timeout: 60_000,
  reporter: [['list'], ['json', { outputFile: './results/report.json' }]],
  use: {
    baseURL: process.env.E2E_BASE_URL ?? 'http://localhost:5174',
    viewport: { width: 1440, height: 1500 }, // the app scrolls inside a full-height panel
    trace: 'retain-on-failure',
  },
})
