import { expect, test } from "@playwright/test";

// Public card pages (F4). No sign-in: these run without the admin password.
test.use({ httpCredentials: undefined });

test.beforeEach(async ({ request }) => {
  await request.get("http://localhost:4010/__reset");
});

test("the catalogue lists cards and searches by every word", async ({ page }) => {
  await page.goto("/cards");
  await expect(page.getByRole("link", { name: /Demo Bank Gold.*Verified/ })).toBeVisible();
  await expect(page.getByRole("link", { name: /Demo Bank Classic.*Not yet verified/ })).toBeVisible();

  await page.getByRole("searchbox", { name: "Search cards by bank or name" }).fill("demo gold");
  await page.getByRole("button", { name: "Search" }).click();
  await expect(page).toHaveURL(/q=demo\+gold/);
  await expect(page.getByRole("link", { name: /Demo Bank Gold/ })).toBeVisible();
  await expect(page.getByRole("link", { name: /Demo Bank Classic/ })).toHaveCount(0);

  await page.goto("/cards?q=platinum");
  await expect(page.getByText("No card matches")).toBeVisible();
});

test("an unverified card shows no numbers", async ({ page }) => {
  await page.goto("/cards/demo-bank-classic");
  await expect(page.getByRole("heading", { name: "Rules not yet verified" })).toBeVisible();
  await expect(page.getByRole("heading", { name: "Rules", exact: true })).toHaveCount(0);
  await expect(page.locator("main")).not.toContainText("points per");
});

test("a rule opens the bank's sentence with its source and date", async ({ page }) => {
  await page.goto("/cards/demo-bank-gold");
  await expect(page).toHaveTitle("Demo Bank Gold reward rules · PointProof");
  await expect(page.getByText(/Rules version 1, published 15 Dec 2026/)).toBeVisible();
  await page.getByRole("button", { name: /10x the base rate on dining/ }).click();
  const sheet = page.getByRole("dialog");
  await expect(sheet).toBeVisible();
  await expect(sheet.locator("blockquote")).toContainText("10X Reward Points on dining");
  await expect(sheet.getByRole("link", { name: "demo-bank.example" })).toHaveAttribute("href", /demo-bank\.example/);
  await expect(sheet).toContainText("as read on 15 Dec 2026. Rules version 1.");
  await sheet.getByRole("button", { name: "Close" }).click();
  await expect(sheet).toBeHidden();
});

test("a reader can report a problem, and too many reports are refused", async ({ page }) => {
  await page.goto("/cards/demo-bank-gold");
  for (let i = 1; i <= 6; i++) {
    await page.getByRole("button", { name: /^Annual fee/ }).click();
    const sheet = page.getByRole("dialog");
    await sheet.getByRole("button", { name: "Report a problem" }).click();
    await sheet.getByLabel("What looks wrong with this rule?").fill(`The fee changed, report ${i}`);
    await sheet.getByRole("button", { name: "Send report" }).click();
    if (i <= 5) {
      await expect(sheet.getByRole("status")).toContainText("A person will check this rule");
    } else {
      await expect(sheet.getByRole("alert")).toContainText("Too many reports from here");
    }
    await sheet.getByRole("button", { name: "Close" }).click();
  }
});

test("an unknown card shows the not-found page and asks search engines not to index it", async ({ page }) => {
  // The page shell streams before the card is looked up, so the status stays 200 (a "soft 404"); noindex covers it.
  await page.goto("/cards/no-such-card");
  await expect(page.getByRole("heading", { name: "This page could not be found." })).toBeVisible();
  await expect(page.locator('meta[name="robots"][content="noindex"]').first()).toBeAttached();
});
