import { expect, test } from "@playwright/test";

test.beforeEach(async ({ request }) => {
  await request.get("http://localhost:4010/__reset");
});

test("the terms history shows each version with the bank's old and new sentences", async ({ page }) => {
  await page.goto("/cards/demo-bank-gold");
  await page.getByRole("link", { name: "Terms history" }).click();
  await expect(page).toHaveURL(/\/cards\/demo-bank-gold\/changes$/);
  await expect(page.getByRole("heading", { name: "Demo Bank Gold: terms history" })).toBeVisible();
  await expect(page.getByRole("heading", { name: "Version 2, current" })).toBeVisible();
  await expect(page.getByText("Changed: Earn rate, Fee")).toBeVisible();
  await expect(page.getByText("Dining drops from 10X to 5X Reward Points", { exact: false }).first()).toBeVisible();
  await expect(page.getByText("Rule removed")).toBeVisible();
  await expect(page.getByText("No longer in the terms")).toBeVisible();
  await expect(page.getByText("The first version we published.")).toBeVisible();
});

test("an unknown card has no history page", async ({ page }) => {
  // A soft 404, like the card page: the shell streams before the card is looked up.
  await page.goto("/cards/no-such-card/changes");
  await expect(page.getByRole("heading", { name: "This page could not be found." })).toBeVisible();
  await expect(page.locator('meta[name="robots"][content="noindex"]').first()).toBeAttached();
});

test("an admin closes a change that makes no difference", async ({ page }) => {
  await page.goto("/admin/changes");
  await expect(page.getByText("Changes found on bank pages")).toBeVisible();
  await expect(page.getByText("Read both versions and label it yourself.")).toBeVisible();
  await page.getByRole("button", { name: "Close, no difference to cardholders" }).first().click();
  await expect(page.getByText("Closed. It will not appear in the card’s history.")).toBeVisible();
  await page.reload();
  await expect(page.getByRole("button", { name: "Close, no difference to cardholders" })).toHaveCount(2);
});
