import { expect, test } from "@playwright/test";

test.beforeEach(async ({ request }) => {
  await request.get("http://localhost:4010/__reset");
});

test("the admin asks for a password", async ({ browser }) => {
  const context = await browser.newContext({ httpCredentials: undefined });
  const response = await context.request.get("/admin");
  expect(response.status()).toBe(401);
  expect(response.headers()["www-authenticate"]).toContain("Basic");
  await context.close();
});

test("the queue shows open checks as the hero figure", async ({ page }) => {
  await page.goto("/admin");
  await expect(page.getByText("Rules waiting for a person")).toBeVisible();
  await expect(page.getByRole("link", { name: /Demo Bank Gold.*version 1/ })).toBeVisible();
});

test("clicking a rule highlights its quote in the document", async ({ page }) => {
  await page.goto("/admin/drafts/7");
  await page.getByRole("button", { name: /no-fuel-rent-wallet/ }).click();
  const mark = page.getByTestId("quote-mark");
  await expect(mark).toHaveCount(1);
  await expect(mark).toHaveText("No Reward Points are earned on fuel, rent or wallet loads.");
});

test("a quote the document does not contain is called out", async ({ page }) => {
  await page.goto("/admin/drafts/7");
  await page.getByRole("button", { name: /^fees/ }).click();
  await expect(page.getByText("Quote not found in the document").first()).toBeVisible();
  await expect(page.getByTestId("quote-mark")).toHaveCount(0);
});

test("publish stays disabled until every check is decided", async ({ page }) => {
  await page.goto("/admin/drafts/7");
  const publish = page.getByRole("button", { name: "Publish version 1" });
  await expect(publish).toBeDisabled();

  for (const key of ["base", "dining-10x", "dining-cap", "no-fuel-rent-wallet", "statement-credit"]) {
    await page.getByRole("button", { name: new RegExp(`^${key}`) }).click();
    await page.getByRole("button", { name: "Approve", exact: true }).click();
    await expect(page.getByRole("button", { name: "Approve", exact: true })).toHaveCount(0);
  }
  await page.getByRole("button", { name: /^fees/ }).click();
  await page.getByRole("button", { name: "Reject", exact: true }).first().click();
  await expect(page.getByRole("button", { name: "Reject", exact: true })).toHaveCount(1);
  await page.getByRole("button", { name: "Reject", exact: true }).click();

  await expect(publish).toBeEnabled();
  await publish.click();
  await expect(page.getByText("golden examples failed")).toBeVisible();
  await expect(page.getByText(/expected\s*200, engine gave\s*20/)).toBeVisible();
});

test("an admin accepts a reader's report", async ({ page }) => {
  await page.goto("/admin/reports");
  await expect(page.getByText("Problems reported by readers")).toBeVisible();
  await expect(page.getByText("The cap looks like 2,000 points")).toBeVisible();
  await page.getByRole("button", { name: "Accept" }).click();
  await expect(page.getByRole("status")).toHaveText("Report accepted.");
  await page.reload();
  await expect(page.getByText("No open reports.")).toBeVisible();
});
