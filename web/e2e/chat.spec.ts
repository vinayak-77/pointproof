import { expect, test, type Page } from "@playwright/test";

// F6: asking in plain words, checked answers with citations, follow-ups, earlier chats and the paused state.
test.use({ httpCredentials: undefined });

const MOCK = "http://localhost:4010";

test.beforeEach(async ({ request }) => {
  await request.get(`${MOCK}/__reset`);
});

async function signIn(page: Page) {
  await page.goto("/ask/chat");
  await expect(page).toHaveURL(/\/signin\?next=%2Fask%2Fchat/);
  await page.getByLabel("Email").fill("asha@example.com");
  await page.getByRole("button", { name: "Email me a code" }).click();
  await expect(page.getByText("We sent a code to asha@example.com")).toBeVisible();
  const { code } = await (await page.request.get(`${MOCK}/__code?email=asha%40example.com`)).json();
  await page.getByLabel("6-digit code").fill(code);
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page).toHaveURL(/\/ask\/chat$/);
}

test("a question gets a checked answer whose citation opens the bank's words", async ({ page }) => {
  await signIn(page);
  await expect(page.getByText("30 questions left today")).toBeVisible();
  await page.getByRole("button", { name: "Which card for dinner at Starbucks, ₹1,500?" }).click();

  await expect(page.getByText(/Use Demo Bank Gold: it earns ₹80\.00 here/)).toBeVisible();
  await expect(page).toHaveURL(/\/ask\/chat\?c=\d+$/);
  await expect(page.getByText("29 questions left today")).toBeVisible();
  await page.getByRole("button", { name: "Source 1, the bank’s words" }).click();
  const sheet = page.getByRole("dialog");
  await expect(sheet).toContainText("Earn 10X Reward Points on dining");
  await expect(sheet.getByRole("link", { name: "All rules for this card, and report a problem" })).toHaveAttribute(
    "href",
    "/cards/demo-bank-gold",
  );
  // The page refreshes once the new chat has its id; the open source must survive that.
  await expect(page.getByRole("link", { name: "New chat" })).toBeAttached();
  await expect(sheet).toBeVisible();
  await sheet.getByRole("button", { name: "Close" }).click();

  // A follow-up stays in the same conversation, and the conversation is listed afterwards.
  await page.getByLabel("Ask a follow-up").fill("What is the annual fee on Demo Bank Gold?");
  await page.getByRole("button", { name: "Ask", exact: true }).click();
  await expect(page.getByText(/annual fee is ₹2,500/)).toBeVisible();
  await page.getByRole("link", { name: "New chat" }).click();
  await expect(page.getByLabel("Your question")).toBeVisible();
  await expect(page.getByText(/annual fee is ₹2,500/)).toHaveCount(0);
  await expect(page.getByRole("link", { name: /Which card for dinner at Starbucks/ })).toBeVisible();
});

test("an answer built from the engine's figures says so, and declines are plain", async ({ page }) => {
  await signIn(page);
  await page.getByLabel("Your question").fill("Which card for my phone bill?");
  await page.keyboard.press("Enter");
  await expect(page.getByText("Built straight from PointProof's figures, because a written answer could not be checked.")).toBeVisible();
  await page.getByLabel("Ask a follow-up").fill("Should I invest in shares?");
  await page.keyboard.press("Enter");
  await expect(page.getByText("I can only help with credit card rewards, fees and terms.")).toBeVisible();
});

test("when chat is paused the Ask tab points to the form", async ({ page }) => {
  await signIn(page);
  await page.request.get(`${MOCK}/__chat-paused`);
  await page.reload();
  await expect(page.getByText("Chat is paused for the rest of this month. The best-card form still works.")).toBeVisible();
  await page.getByRole("link", { name: "Open the best-card form" }).click();
  await expect(page).toHaveURL(/\/ask$/);
  await expect(page.getByRole("link", { name: "Or ask in your own words" })).toBeVisible();
});
