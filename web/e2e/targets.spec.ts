import { expect, test, type Page } from "@playwright/test";

// F11: milestone and fee waiver progress on a wallet card, with "worth it?" from core.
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

test("progress, deadline and the comparison show for each target", async ({ page }) => {
  await signInWithGold(page);
  const section = page.getByRole("region", { name: "Milestones and fee waiver" });
  await expect(section.getByText("₹1,50,000 this quarter")).toBeVisible();
  await expect(section.getByRole("progressbar", { name: /₹1,50,000 this quarter: 66% spent/ })).toHaveAttribute("aria-valuenow", "66");
  await expect(section.getByRole("link", { name: /^₹50,000 ?, see the bank/ })).toHaveAttribute("href", "/cards/demo-bank-gold");
  await expect(section.getByText("16 days left, until 31 Dec 2026")).toBeVisible();
  await expect(section.getByText("Moving ₹50,000 of your usual spending here earns ₹1,266.40 more than Demo Cashback.")).toBeVisible();
  // Card-year targets wait for the anniversary and come last.
  await expect(section.getByText("Set your card anniversary to track this.")).toHaveCount(2);
  await expect(section.getByRole("listitem").last()).toContainText("Annual fee waiver");
});

test("setting the anniversary shows the card-year targets", async ({ page }) => {
  await signInWithGold(page);
  await page.getByRole("button", { name: "Edit details" }).click();
  await page.getByLabel("Anniversary month").selectOption("4");
  await page.getByLabel("Anniversary year").fill("2025");
  await page.getByRole("button", { name: "Save", exact: true }).click();
  const section = page.getByRole("region", { name: "Milestones and fee waiver" });
  await expect(section.getByText("Set your card anniversary to track this.")).toHaveCount(0);
  await expect(section.getByText("counting the ₹2,500 fee waived")).toBeVisible();
  await expect(section.getByText("Reached. This period ends on 31 Mar 2027")).toBeVisible();
});
