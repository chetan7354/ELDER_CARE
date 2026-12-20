import { defineConfig } from "@playwright/test";

/**
 * End-to-end tests against a running stack (API + web). See TESTING.md.
 * Requires E2E_ADMIN_EMAIL / E2E_ADMIN_PASSWORD for a bootstrap admin on the API under test.
 */
export default defineConfig({
  testDir: "./e2e",
  timeout: 60_000,
  workers: 1,
  use: {
    baseURL: process.env.E2E_BASE_URL ?? "http://localhost:3000",
    channel: process.env.E2E_BROWSER_CHANNEL ?? "chrome",
    trace: "retain-on-failure",
  },
});
