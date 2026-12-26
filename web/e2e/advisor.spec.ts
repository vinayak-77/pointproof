import { expect, test, type Page } from "@playwright/test";

// F12: spending profile, every verified card ranked for it, and keep / downgrade / cancel for a wallet card.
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

test("the questionnaire fills the profile and ranks every verified card", async ({ page }) => {
  await signInWithGold(page);
  await page.getByRole("link", { name: "Compare cards" }).click();
  await expect(page.getByText("Record a few spends or fill in the questionnaire to compare cards.")).toBeVisible();

  await page.getByRole("button", { name: "Fill in the questionnaire" }).click();
  await page.getByLabel("Other, ₹ a month").fill("-5");
  await page.getByRole("button", { name: "Compare cards" }).click();
  await expect(page.getByRole("alert").filter({ hasText: "This spending is not valid" })).toContainText("other: rupees a month");
  await expect(page.getByLabel("Other, ₹ a month")).toHaveValue("-5");

  await page.getByLabel("Other, ₹ a month").fill("20,000");
  await page.getByRole("button", { name: "Compare cards" }).click();
  await expect(page.getByText("From your answers to the questionnaire.")).toBeVisible();
  await expect(page.getByText("₹2,40,000 a year").first()).toBeVisible();

  const ranked = page.getByRole("region", { name: "Every verified card, on this spending" }).locator("ol > li");
  await expect(ranked).toHaveCount(3);
  await expect(ranked.first()).toContainText("Demo Cashback");
  await expect(ranked.first()).toContainText("₹3,623.20 more than Demo Bank Gold");
  await expect(ranked.last()).toContainText("In your wallet");
  await expect(ranked.last()).toContainText("costs you ₹1,223.20");
  await expect(page.getByRole("link", { name: /^₹2,400\.00 ?, see the bank/ }).first()).toHaveAttribute("href", "/cards/demo-cashback");
});

test("the verdict shows keep, downgrade and cancel with the best one marked", async ({ page }) => {
  await signInWithGold(page);
  await page.getByRole("link", { name: "Keep, downgrade or cancel this card?" }).click();
  await expect(page.getByText("Record a few spends or fill in the questionnaire to see a verdict.")).toBeVisible();

  await page.goto("/advisor");
  await page.getByRole("button", { name: "Fill in the questionnaire" }).click();
  await page.getByLabel("Dining, ₹ a month").fill("20000");
  await page.getByRole("button", { name: "Compare cards" }).click();
  await expect(page.getByText("From your answers to the questionnaire.")).toBeVisible();

  await page.goto("/wallet");
  await page.getByRole("link", { name: "Keep, downgrade or cancel this card?" }).click();
  await expect(page.getByRole("heading", { name: "Demo Bank Gold: keep, downgrade or cancel" })).toBeVisible();
  const rows = page.getByRole("region", { name: "The three choices, a year" }).getByRole("listitem");
  await expect(rows).toHaveCount(3);
  await expect(rows.nth(0)).toContainText("Keep");
  await expect(rows.nth(1)).toContainText("Downgrade to Demo Percent Back · Best");
  await expect(rows.nth(2)).toContainText("You hold no other card with verified rules");
  await expect(page.getByText("₹10,516.00 more than keeping it")).toBeVisible();
  await expect(page.getByText("not financial advice")).toBeVisible();
});
