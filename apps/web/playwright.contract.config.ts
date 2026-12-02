import { defineConfig } from '@playwright/test'

export default defineConfig({
  testDir: './tests',
  grep: /@contract\b/,
  forbidOnly: true,
})
