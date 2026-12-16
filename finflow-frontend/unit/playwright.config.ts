import { defineConfig } from '@playwright/test'

// Plain function tests: no browser and no running app.
export default defineConfig({ testDir: '.', outputDir: '../e2e/results/unit' })
