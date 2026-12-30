import { expect, test, type Page } from "@playwright/test";

// F5: which card to use for a purchase, the proof behind the figure, and "I paid with this card".
test.use({ httpCredentials: undefined });

const MOCK = "http://localhost:4010";

test.beforeEach(async ({ request }) => {
  await request.get(`${MOCK}/__reset`);
});

async function signInWith(page: Page, cards: string[]) {
  await page.goto("/ask");
  await expect(page).toHaveURL(/\/signin\?next=%2Fask/);
  await page.getByLabel("Email").fill("asha@example.com");
  await page.getByRole("button", { name: "Email me a code" }).click();
  await expect(page.getByText("We sent a code to asha@example.com")).toBeVisible();
  const { code } = await (await page.request.get(`${MOCK}/__code?email=asha%40example.com`)).json();
  await page.getByLabel("6-digit code").fill(code);
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page).toHaveURL(/\/ask$/);
  for (const name of cards) {
    await page.goto("/wallet/add");
    await page.getByRole("button", { name: `Add ${name}` }).click();
    await expect(page).toHaveURL(/\/wallet$/);
  }
  await page.goto("/ask");
}

test("the best card is brought into view on mobile, others are ledger rows, and the proof opens", async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 800 });
  await page.emulateMedia({ reducedMotion: "reduce" });
  await signInWith(page, ["Demo Bank Gold", "Demo Cashback", "Demo Bank Classic"]);
  await page.getByLabel("Shop or website").fill("Starbucks");
  await page.getByLabel("Amount in rupees").fill("1500");
  await page.getByRole("button", { name: "Compare my cards" }).click();

  const result = page.getByRole("region", { name: "Use Demo Bank Gold" });
  await expect(result).toBeFocused();
  await expect(result).toBeInViewport({ ratio: 0.9 });
  await expect(page.getByText("Demo Bank Gold earns ₹80.00 here, ₹65.00 more than your Demo Cashback.")).toBeVisible();
  await expect(page.getByText("₹65.00 less")).toBeVisible();
  await expect(page.getByText("Not verified", { exact: true })).toBeVisible();

  await page.getByRole("button", { name: /₹80\.00 ?, show how this was worked out/ }).click();
  const sheet = page.getByRole("dialog");
  await expect(sheet).toContainText("360 bonus points");
  await expect(sheet).toContainText("Rules version 1");
  await expect(sheet).toContainText("statement-cycle limits are counted by calendar month");
  await sheet.getByRole("button", { name: "Close" }).click();

  await page.getByRole("button", { name: "I paid with Demo Bank Gold" }).click();
  await expect(page.getByText("Recorded. It now counts towards Demo Bank Gold’s limits.")).toBeVisible();
  const spends = await (await page.request.get(`${MOCK}/__spends`)).json();
  expect(spends).toHaveLength(1);
  expect(spends[0]).toMatchObject({ amount: 1500, category: "dining", channel: "offline" });
});

test("an unknown shop asks for a category instead of guessing", async ({ page }) => {
  await signInWith(page, ["Demo Bank Gold"]);
  await page.getByLabel("Shop or website").fill("Sharma Sweets");
  await page.getByLabel("Amount in rupees").fill("800");
  await page.getByRole("button", { name: "Compare my cards" }).click();
  await expect(page.getByText("PointProof does not know this shop yet")).toBeVisible();

  const category = page.getByLabel("Category (needed for this shop)");
  await expect(category).toBeFocused();
  await category.selectOption("dining");
  await page.getByRole("button", { name: "Compare my cards" }).click();
  await expect(page.getByRole("heading", { name: "Use Demo Bank Gold" })).toBeVisible();
});

test("with no cards the answer points to the wallet", async ({ page }) => {
  await signInWith(page, []);
  await page.getByLabel("Amount in rupees").fill("500");
  await page.getByLabel("Category, if PointProof gets it wrong").selectOption("groceries");
  await page.getByRole("button", { name: "Compare my cards" }).click();
  await expect(page.getByText("Add a card to your wallet to compare.")).toBeVisible();
  await expect(page.getByRole("link", { name: "Add a card" })).toBeVisible();
});
