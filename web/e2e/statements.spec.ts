import { expect, test, type Page } from "@playwright/test";

// F7: upload a statement, read the report, fix a category, and see a failure the user can act on.
test.use({ httpCredentials: undefined });

const MOCK = "http://localhost:4010";
const PDF = { mimeType: "application/pdf", buffer: Buffer.from("%PDF-1.4\n% fictional Demo Bank statement\n") };

test.beforeEach(async ({ request }) => {
  await request.get(`${MOCK}/__reset`);
});

async function signInWithGold(page: Page) {
  const email = "asha@example.com";
  await page.goto("/statements");
  await page.getByLabel("Email").fill(email);
  await page.getByRole("button", { name: "Email me a code" }).click();
  await expect(page.getByText(`We sent a code to ${email}`)).toBeVisible();
  const { code } = await (await page.request.get(`${MOCK}/__code?email=${encodeURIComponent(email)}`)).json();
  await page.getByLabel("6-digit code").fill(code);
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page).toHaveURL(/\/statements$/);
  await expect(page.getByText("Add the card first, so PointProof knows its rules.")).toBeVisible();
  await page.goto("/wallet/add");
  await page.getByRole("button", { name: "Add Demo Bank Gold" }).click();
  await expect(page).toHaveURL(/\/wallet$/);
  await page.goto("/statements");
}

test("an uploaded statement shows what the card missed and takes a category fix", async ({ page }) => {
  await signInWithGold(page);
  await expect(page.getByText("No statements yet.")).toBeVisible();

  await page.getByLabel("Statement PDF, up to 10 MB").setInputFiles({ ...PDF, name: "notes.pdf", buffer: Buffer.from("not a pdf") });
  await page.getByRole("button", { name: "Upload statement" }).click();
  await expect(page.getByRole("alert").filter({ hasText: "cannot be uploaded" })).toContainText("file: choose a PDF statement");

  await page.getByLabel("Statement PDF, up to 10 MB").setInputFiles({ ...PDF, name: "nov-2026.pdf" });
  await page.getByRole("button", { name: "Upload statement" }).click();
  await expect(page).toHaveURL(/\/statements\/\d+$/);
  await expect(page.getByText("₹19.60", { exact: true })).toBeVisible();
  await expect(page.getByText("more with the best card for each purchase")).toBeVisible();
  await expect(page.getByRole("link", { name: /^₹22\.40 ?, see the bank/ })).toHaveAttribute("href", "/cards/demo-bank-gold");

  const gaps = page.getByRole("region", { name: "Where the difference is" }).locator("li");
  await expect(gaps).toHaveCount(3);
  await expect(gaps.first()).toContainText("Hotels");
  await expect(gaps.first()).toContainText("₹10.50 more");

  const txns = page.getByRole("region", { name: "Transactions" }).locator("li");
  await expect(txns).toHaveCount(4);
  await expect(txns.nth(2)).toContainText("₹5,000.00 paid in");
  await expect(txns.nth(3)).toContainText("International");

  await page.getByLabel("Category of SWIGGY BENGALURU").selectOption("dining");
  await expect(txns.first()).toContainText("Dining, set by you");

  await page.getByRole("link", { name: "Back to statements" }).click();
  await expect(page.getByRole("link", { name: /Demo Bank Gold.*1 Nov 2026 to 30 Nov 2026/ })).toContainText("4 transactions");
});

test("a statement that cannot be opened says why", async ({ page }) => {
  await signInWithGold(page);
  await page.getByLabel("Statement PDF, up to 10 MB").setInputFiles({ ...PDF, name: "locked.pdf" });
  await page.getByLabel("PDF password, if it has one").fill("wrong");
  await page.getByRole("button", { name: "Upload statement" }).click();
  await expect(page).toHaveURL(/\/statements\/\d+$/);
  await expect(page.getByText("The PDF password is wrong. Upload the statement again with the right password.")).toBeVisible();
  await expect(page.getByRole("region", { name: "Transactions" })).toHaveCount(0);
});

test("the report appears on its own when the statement has been read", async ({ page }) => {
  await signInWithGold(page);
  await page.getByLabel("Statement PDF, up to 10 MB").setInputFiles({ ...PDF, name: "slow.pdf" });
  await page.getByRole("button", { name: "Upload statement" }).click();
  await expect(page).toHaveURL(/\/statements\/\d+$/);
  await expect(page.getByText("Reading the statement. This can take a few minutes")).toBeVisible();
  await expect(page.getByText("more with the best card for each purchase")).toBeVisible({ timeout: 15_000 });
});
