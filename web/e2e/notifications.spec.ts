import { expect, test, type Page } from "@playwright/test";

// F8: the unread count, the inbox, opening one, and marking all read.
test.use({ httpCredentials: undefined });

const MOCK = "http://localhost:4010";

test.beforeEach(async ({ request }) => {
  await request.get(`${MOCK}/__reset`);
});

async function signIn(page: Page, email: string) {
  await page.goto("/signin");
  await page.getByLabel("Email").fill(email);
  await page.getByRole("button", { name: "Email me a code" }).click();
  await expect(page.getByText(`We sent a code to ${email}`)).toBeVisible();
  const { code } = await (await page.request.get(`${MOCK}/__code?email=${encodeURIComponent(email)}`)).json();
  await page.getByLabel("6-digit code").fill(code);
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page).toHaveURL(/\/wallet$/);
}

test("the nav shows the unread count and opening one marks it read", async ({ page }) => {
  await signIn(page, "asha@example.com");
  await page.request.get(`${MOCK}/__notify?email=asha%40example.com`);
  await page.goto("/notifications");

  await expect(page.getByRole("link", { name: /^Notifications ?, 3 unread$/ }).first()).toBeVisible();
  await expect(page.getByText("3 unread", { exact: true })).toBeVisible();
  const items = page.getByRole("main").getByRole("listitem");
  await expect(items).toHaveCount(3);
  await expect(items.first()).toContainText("Demo Bank Gold: milestone reached"); // newest first

  await items.first().getByRole("link").click();
  await expect(page.getByRole("heading", { name: "Demo Bank Gold: milestone reached" })).toBeVisible();
  await expect(page.getByRole("link", { name: "Open" })).toHaveAttribute("href", "/cards/demo-bank-gold");
  await expect(page.getByRole("link", { name: /^Notifications ?, 2 unread$/ }).first()).toBeVisible();

  await page.getByRole("link", { name: "All notifications" }).click();
  await page.getByRole("button", { name: "Mark all as read" }).click();
  await expect(page.getByText("All read")).toBeVisible();
  await expect(page.getByRole("link", { name: "Notifications", exact: true }).first()).toBeVisible();
});

test("an empty inbox says what will appear, and pages hold twenty", async ({ page }) => {
  await signIn(page, "ravi@example.com");
  await page.goto("/notifications");
  await expect(page.getByText("Nothing yet.")).toBeVisible();

  await page.request.get(`${MOCK}/__notify?email=ravi%40example.com&count=23`);
  await page.goto("/notifications");
  await expect(page.getByRole("main").getByRole("listitem")).toHaveCount(20);
  await page.getByRole("link", { name: "Older" }).click();
  await expect(page).toHaveURL(/page=1/);
  await expect(page.getByRole("main").getByRole("listitem")).toHaveCount(3);
  await expect(page.getByRole("link", { name: "Newer" })).toBeVisible();
});

test("another user's notification is not found", async ({ page }) => {
  await signIn(page, "asha@example.com");
  await page.request.get(`${MOCK}/__notify?email=asha%40example.com&count=1`);
  await page.context().clearCookies();
  await signIn(page, "ravi@example.com");
  const response = await page.goto("/notifications/1000");
  await expect(page.getByText(/not found|could not be found|404/i).first()).toBeVisible();
  expect(response?.status()).toBeLessThan(500);
});
