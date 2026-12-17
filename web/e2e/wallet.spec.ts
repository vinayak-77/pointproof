import { expect, test, type Page } from "@playwright/test";

// F3: sign-in with an email code, the wallet, token refresh, sign-out and account deletion.
test.use({ httpCredentials: undefined });

const MOCK = "http://localhost:4010";

test.beforeEach(async ({ request }) => {
  await request.get(`${MOCK}/__reset`);
});

async function signIn(page: Page, email = "asha@example.com") {
  await page.goto("/wallet");
  await expect(page).toHaveURL(/\/signin\?next=%2Fwallet/);
  await page.getByLabel("Email").fill(email);
  await page.getByRole("button", { name: "Email me a code" }).click();
  await expect(page.getByText(`We sent a code to ${email}`)).toBeVisible();
  const { code } = await (await page.request.get(`${MOCK}/__code?email=${encodeURIComponent(email)}`)).json();
  await page.getByLabel("6-digit code").fill(code);
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page).toHaveURL(/\/wallet$/);
}

test("a wrong code is refused with the attempts left", async ({ page }) => {
  await page.goto("/signin");
  await page.getByLabel("Email").fill("asha@example.com");
  await page.getByRole("button", { name: "Email me a code" }).click();
  await page.getByLabel("6-digit code").fill("000000");
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page.getByRole("alert").filter({ hasText: "code" })).toContainText("That code is not right (4 attempts left).");
});

test("an empty wallet asks for cards, and a card can be added and set up", async ({ page }) => {
  await signIn(page);
  await expect(page.getByRole("heading", { name: "Add the cards you hold" })).toBeVisible();
  await page.getByRole("link", { name: "Add a card" }).click();
  await page.getByRole("button", { name: "Add Demo Bank Gold" }).click();
  await expect(page).toHaveURL(/\/wallet$/);
  await expect(page.getByText("Statement day not set.")).toBeVisible();

  await page.getByRole("button", { name: "Edit details" }).click();
  await page.getByLabel("Nickname (optional, never a card number)").fill("4111 1111 1111 1111");
  await page.getByRole("button", { name: "Save" }).click();
  await expect(page.getByRole("alert").filter({ hasText: "settings" })).toContainText("this looks like a card number");

  await page.getByLabel("Nickname (optional, never a card number)").fill("Daily card");
  await page.getByLabel("Statement day").fill("12");
  await page.getByLabel("How you redeem points").selectOption("statement_credit");
  await page.getByRole("button", { name: "Save" }).click();
  await expect(page.getByText("Statement on the 12th. Redeem as statement credit.")).toBeVisible();

  await page.goto("/wallet/add");
  await expect(page.getByText("In your wallet")).toBeVisible();
});

test("the proxy refreshes an access token about to expire", async ({ page, request }) => {
  await request.get(`${MOCK}/__short-access`);
  await signIn(page);
  await page.goto("/account");
  await expect(page.getByText("asha@example.com")).toBeVisible();
  const { refresh_count } = await (await request.get(`${MOCK}/__stats`)).json();
  expect(refresh_count).toBeGreaterThan(0);
});

test("signing out and deleting the account end the session", async ({ page }) => {
  await signIn(page);
  await page.goto("/account");
  await page.getByRole("button", { name: "Sign out" }).click();
  await expect(page).toHaveURL(/\/$/);
  await page.goto("/wallet");
  await expect(page).toHaveURL(/\/signin/);

  await signIn(page, "ravi@example.com");
  await page.goto("/account");
  await page.getByRole("button", { name: "Delete my account" }).click();
  await page.getByRole("button", { name: "Yes, delete everything" }).click();
  await expect(page).toHaveURL(/\/signin\?deleted=1/);
  await expect(page.getByText("Your account is deleted.")).toBeVisible();
});

test("the app can be installed", async ({ request }) => {
  const manifest = await (await request.get("/manifest.webmanifest")).json();
  expect(manifest.start_url).toBe("/wallet");
  expect(manifest.icons.map((i: { sizes: string }) => i.sizes)).toContain("512x512");
  expect((await request.get("/icon-192.png")).status()).toBe(200);
});
