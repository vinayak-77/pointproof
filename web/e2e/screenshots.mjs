// Takes the review-gate screenshots (360 and 1280 wide, light and dark) against the mock core-api.
// Start the mock and `next start -p 3100` first (see playwright.config.ts for the env), then:
//   node e2e/screenshots.mjs ../docs/screenshots/f2 f2
//   node e2e/screenshots.mjs ../docs/screenshots/f4 f4
import { mkdirSync } from "node:fs";
import { chromium } from "playwright";

const out = process.argv[2] ?? "screenshots";
mkdirSync(out, { recursive: true });
const base = process.env.BASE_URL ?? "http://localhost:3100";

const set = process.argv[3] ?? "f2";
const f2 = [
  { name: "queue", path: "/admin" },
  { name: "draft", path: "/admin/drafts/7", click: /^dining-10x/ },
  { name: "draft-missing-quote", path: "/admin/drafts/7", click: /^fees/ },
  { name: "card", path: "/admin/cards/1" },
  { name: "add-card", path: "/admin/cards/new" },
  { name: "jobs", path: "/admin/jobs" },
];
const f4 = [
  { name: "home", path: "/" },
  { name: "catalogue", path: "/cards" },
  { name: "catalogue-empty", path: "/cards?q=platinum" },
  { name: "card", path: "/cards/demo-bank-gold" },
  { name: "card-proof", path: "/cards/demo-bank-gold", click: /10x the base rate on dining/, report: true },
  { name: "card-unverified", path: "/cards/demo-bank-classic" },
  { name: "reports", path: "/admin/reports" },
];
const f3 = [
  { name: "signin", path: "/signin", fresh: true },
  { name: "signin-code", path: "/signin", fresh: true, codeStep: true },
  { name: "wallet-empty", path: "/wallet" },
  { name: "add-card", path: "/wallet/add", addGold: true },
  { name: "wallet", path: "/wallet" },
  { name: "wallet-edit", path: "/wallet", click: /^Edit details$/ },
  { name: "account", path: "/account" },
  { name: "ask", path: "/ask" },
];
const pages = set === "f4" ? f4 : set === "f3" ? f3 : f2;
const MOCK = process.env.MOCK_URL ?? "http://localhost:4010";

async function signIn(page, email) {
  await page.goto(base + "/signin");
  await page.getByLabel("Email").fill(email);
  await page.getByRole("button", { name: "Email me a code" }).click();
  await page.getByText("We sent a code").waitFor();
  const { code } = await (await page.request.get(`${MOCK}/__code?email=${encodeURIComponent(email)}`)).json();
  await page.getByLabel("6-digit code").fill(code);
  await page.getByRole("button", { name: "Sign in" }).click();
  await page.waitForURL(/\/wallet$/);
}

const browser = await chromium.launch();
for (const scheme of ["light", "dark"]) {
  for (const width of [360, 1280]) {
    const context = await browser.newContext({
      viewport: { width, height: 800 },
      deviceScaleFactor: 2,
      colorScheme: scheme,
      httpCredentials: { username: "reviewer", password: "test-password" },
    });
    const page = await context.newPage();
    if (set === "f3") {
      await page.request.get(`${MOCK}/__reset`);
      await signIn(page, `screens-${scheme}-${width}@example.com`);
    }
    for (const p of pages) {
      if (p.fresh) {
        const fresh = await browser.newContext({ viewport: { width, height: 800 }, deviceScaleFactor: 2, colorScheme: scheme });
        const fp = await fresh.newPage();
        await fp.goto(base + p.path, { waitUntil: "networkidle" });
        if (p.codeStep) {
          await fp.getByLabel("Email").fill("asha@example.com");
          await fp.getByRole("button", { name: "Email me a code" }).click();
          await fp.getByText("We sent a code").waitFor();
        }
        await fp.screenshot({ path: `${out}/${p.name}-${width}-${scheme}.png`, fullPage: true });
        await fresh.close();
        continue;
      }
      await page.goto(base + p.path, { waitUntil: "networkidle" });
      if (p.click) await page.getByRole("button", { name: p.click }).click();
      if (p.report) await page.getByRole("button", { name: "Report a problem" }).click();
      if (p.addGold) {
        await page.screenshot({ path: `${out}/${p.name}-${width}-${scheme}.png`, fullPage: true });
        await page.getByRole("button", { name: "Add Demo Bank Gold" }).click();
        await page.waitForURL(/\/wallet$/);
        continue;
      }
      await page.screenshot({ path: `${out}/${p.name}-${width}-${scheme}.png`, fullPage: !p.click });
    }
    await context.close();
  }
}
await browser.close();
console.log(`saved to ${out}`);
