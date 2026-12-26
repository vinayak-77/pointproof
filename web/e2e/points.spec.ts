import { expect, test, type Page } from "@playwright/test";

// F10: points lots on a wallet card, valued by core, with reminders before they expire.
test.use({ httpCredentials: undefined });

const MOCK = "http://localhost:4010";

test.beforeEach(async ({ request }) => {
  await request.get(`${MOCK}/__reset`);
});

async function signInWithGold(page: Page) {
  const email = "asha@example.com";
  await page.goto("/wallet");
  await page.getByLabel("Email").fill(email);
  await page.getByRole("button", { name: "Email me a code" }).click();
  await expect(page.getByText(`We sent a code to ${email}`)).toBeVisible();
  const { code } = await (await page.request.get(`${MOCK}/__code?email=${encodeURIComponent(email)}`)).json();
  await page.getByLabel("6-digit code").fill(code);
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page).toHaveURL(/\/wallet$/);
  await page.getByRole("link", { name: "Add a card" }).click();
  await page.getByRole("button", { name: "Add Demo Bank Gold" }).click();
  await expect(page).toHaveURL(/\/wallet$/);
}

test("points are added with their expiry and valued, soonest first", async ({ page }) => {
  await signInWithGold(page);
  await expect(page.getByText("Add your points balance and its expiry date")).toBeVisible();

  await page.getByRole("button", { name: "Add points" }).click();
  await page.getByLabel("Points", { exact: true }).fill("12,000");
  await page.getByLabel("Expiry date").fill("2027-01-29");
  await page.getByRole("button", { name: "Save points" }).click();

  await expect(page.getByText("12,000 pts")).toBeVisible();
  await expect(page.getByText("Expire in 45 days, on 29 Jan 2027")).toBeVisible();
  await expect(page.getByRole("link", { name: /^₹6,000\.00 ?, see the bank/ })).toHaveAttribute("href", "/cards/demo-bank-gold");
  await expect(page.getByText("on the partner portal")).toBeVisible();

  await page.getByRole("button", { name: "Add points" }).click();
  await page.getByLabel("Points", { exact: true }).fill("800");
  await page.getByLabel("Expiry date").fill("2026-12-20");
  await page.getByRole("button", { name: "Save points" }).click();
  const rows = page.getByRole("region", { name: "Points and expiry" }).getByRole("listitem");
  await expect(rows.first()).toContainText("800 pts");
  await expect(rows.first()).toContainText("Expire in 5 days");
});

test("a refused lot keeps what was typed, and a lot can be removed", async ({ page }) => {
  await signInWithGold(page);
  await page.getByRole("button", { name: "Add points" }).click();
  await page.getByLabel("Points", { exact: true }).fill("500");
  await page.getByLabel("Expiry date").fill("2026-01-01");
  await page.getByRole("button", { name: "Save points" }).click();
  await expect(page.getByRole("alert").filter({ hasText: "points" })).toContainText("These points are not valid");
  await expect(page.getByLabel("Points", { exact: true })).toHaveValue("500");

  await page.getByLabel("Expiry date").fill("2027-06-30");
  await page.getByRole("button", { name: "Save points" }).click();
  await expect(page.getByText("500 pts")).toBeVisible();
  await page.getByRole("button", { name: "Remove 500 points" }).click();
  await expect(page.getByText("500 pts")).toHaveCount(0);
});

test("a cashback card offers no points form", async ({ page }) => {
  await signInWithGold(page);
  await page.getByRole("link", { name: "Add a card" }).click();
  await page.getByRole("button", { name: "Add Demo Cashback" }).click();
  await expect(page).toHaveURL(/\/wallet$/);
  await expect(page.getByRole("link", { name: /Demo Cashback/ })).toBeVisible();
  await expect(page.getByRole("button", { name: "Add points" })).toHaveCount(1); // Gold's only
});
