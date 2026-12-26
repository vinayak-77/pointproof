import { expect, test } from "@playwright/test";

test.beforeEach(async ({ request }) => {
  await request.get("http://localhost:4010/__reset");
});

test("an address that is not invited is told sign-in is invite-only", async ({ browser }) => {
  const context = await browser.newContext({ httpCredentials: undefined });
  const page = await context.newPage();
  await page.goto("/signin");
  await page.getByLabel("Email").fill("uninvited@example.com");
  await page.getByRole("button", { name: "Email me a code" }).click();
  await expect(page.getByText("PointProof is invite-only for now.")).toBeVisible();
  await context.close();
});

test("a visitor sends feedback from a card page and the admin reads it", async ({ page }) => {
  await page.goto("/cards/demo-bank-gold");
  await page.getByRole("link", { name: "Send feedback" }).click();
  await expect(page).toHaveURL(/\/feedback\?from=%2Fcards%2Fdemo-bank-gold$/);
  await expect(page.getByText("About the page /cards/demo-bank-gold")).toBeVisible();
  await page.getByRole("button", { name: "Send feedback" }).click();
  await expect(page.getByText("Write a few words first.")).toBeVisible();
  await page.getByLabel("What should we fix or add?").fill("The dining cap needs a clearer note.");
  await page.getByRole("button", { name: "Send feedback" }).click();
  await expect(page.getByText("Thank you. Your message has been sent.")).toBeVisible();

  await page.goto("/admin/feedback");
  await expect(page.getByText("The dining cap needs a clearer note.")).toBeVisible();
  await page.getByRole("button", { name: "Mark as read" }).first().click();
  await expect(page.getByText("Marked as read.")).toBeVisible();
});

test("the admin invites and removes an address", async ({ page }) => {
  await page.goto("/admin/invites");
  await expect(page.getByText("Sign-in is invite-only")).toBeVisible();
  await page.getByLabel("Email").fill("meera@example.com");
  await page.getByLabel("Note, optional").fill("From the office");
  await page.getByRole("button", { name: "Invite", exact: true }).click();
  await expect(page.getByText("meera@example.com")).toBeVisible();
  await page.getByRole("button", { name: "Remove meera@example.com" }).click();
  await expect(page.getByText("meera@example.com")).toHaveCount(0);
});
