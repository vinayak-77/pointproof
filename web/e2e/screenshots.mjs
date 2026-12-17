// Takes the review-gate screenshots (360 and 1280 wide, light and dark) against the mock core-api.
// Start the mock and `next start -p 3100` first (see playwright.config.ts for the env), then:
//   node e2e/screenshots.mjs ../docs/screenshots/f2
import { mkdirSync } from "node:fs";
import { chromium } from "playwright";

const out = process.argv[2] ?? "screenshots";
mkdirSync(out, { recursive: true });
const base = process.env.BASE_URL ?? "http://localhost:3100";

const pages = [
  { name: "queue", path: "/admin" },
  { name: "draft", path: "/admin/drafts/7", click: /^dining-10x/ },
  { name: "draft-missing-quote", path: "/admin/drafts/7", click: /^fees/ },
  { name: "card", path: "/admin/cards/1" },
  { name: "add-card", path: "/admin/cards/new" },
  { name: "jobs", path: "/admin/jobs" },
];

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
    for (const p of pages) {
      await page.goto(base + p.path, { waitUntil: "networkidle" });
      if (p.click) await page.getByRole("button", { name: p.click }).click();
      await page.screenshot({ path: `${out}/${p.name}-${width}-${scheme}.png`, fullPage: true });
    }
    await context.close();
  }
}
await browser.close();
console.log(`saved to ${out}`);
