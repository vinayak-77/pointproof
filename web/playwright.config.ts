import { defineConfig, devices } from "@playwright/test";

// Smoke test of the admin against a mocked core-api (e2e/mock-core.mjs). Run after `npm run build`.
const MOCK = 4010;
const WEB = 3100;

export default defineConfig({
  testDir: "e2e",
  workers: 1,
  reporter: "list",
  use: {
    baseURL: `http://localhost:${WEB}`,
    httpCredentials: { username: "reviewer", password: "test-password" },
  },
  projects: [{ name: "chromium", use: { ...devices["Desktop Chrome"] } }],
  webServer: [
    {
      command: "node e2e/mock-core.mjs",
      port: MOCK,
      env: { ADMIN_API_TOKEN: "test-admin-token", WEB_API_TOKEN: "test-web-token", MOCK_CORE_PORT: String(MOCK) },
      reuseExistingServer: false,
    },
    {
      command: `npx next start -p ${WEB}`,
      port: WEB,
      env: {
        CORE_API_URL: `http://localhost:${MOCK}`,
        ADMIN_API_TOKEN: "test-admin-token",
        WEB_API_TOKEN: "test-web-token",
        ADMIN_UI_USER: "reviewer",
        ADMIN_UI_PASSWORD: "test-password",
      },
      reuseExistingServer: false,
    },
  ],
});
