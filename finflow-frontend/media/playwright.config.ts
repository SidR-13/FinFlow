import { defineConfig } from '@playwright/test'

// Records the README dashboard clip against the demo started by scripts/demo.sh.
// Not part of `npm run e2e` (its own testDir). Run through scripts/record-media.sh.
export default defineConfig({
  testDir: '.',
  outputDir: process.env.MEDIA_OUT ?? './results',
  workers: 1,
  retries: 0,
  timeout: 120_000,
  reporter: [['list']],
  use: {
    baseURL: process.env.DEMO_WEB_URL ?? 'http://localhost:15173',
    viewport: { width: 1280, height: 800 },
    video: { mode: 'on', size: { width: 1280, height: 800 } },
  },
})
