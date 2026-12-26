// Takes the review-gate screenshots (360 and 1280 wide, light and dark) against the mock core-api.
// Start the mock and `next start -p 3100` first (see playwright.config.ts for the env), then:
//   node e2e/screenshots.mjs ../docs/screenshots/f2 f2
//   node e2e/screenshots.mjs ../docs/screenshots/f4 f4
//   node e2e/screenshots.mjs ../docs/screenshots/f5 f5
//   node e2e/screenshots.mjs ../docs/screenshots/f8 f8
//   node e2e/screenshots.mjs ../docs/screenshots/f10 f10
//   node e2e/screenshots.mjs ../docs/screenshots/f11 f11
//   node e2e/screenshots.mjs ../docs/screenshots/f12 f12
//   node e2e/screenshots.mjs ../docs/screenshots/f7 f7
//   node e2e/screenshots.mjs ../docs/screenshots/f9 f9
//   node e2e/screenshots.mjs ../docs/screenshots/r1 r1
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
// F9: the admin list of changes found on bank pages, and the public terms history in each state.
const f9 = [
  { name: "changes", path: "/admin/changes", wait: "Open changes" },
  { name: "change-closed", path: "/admin/changes", click: /^Close, no difference/, wait: "Closed. It will not appear" },
  { name: "history", path: "/cards/demo-bank-gold/changes", wait: "Version 2" },
  { name: "history-first-version", path: "/cards/demo-cashback/changes", wait: "The first version we published." },
  { name: "history-unverified", path: "/cards/demo-bank-classic/changes", wait: "No version of this card" },
  { name: "card-history-link", path: "/cards/demo-bank-gold", wait: "Terms history" },
];
// R1: feedback page and its states, the admin feedback and invite lists.
const r1 = [
  { name: "feedback", path: "/feedback?from=%2Fcards%2Fdemo-bank-gold", wait: "About the page" },
  { name: "feedback-empty-error", path: "/feedback", click: /^Send feedback$/, wait: "Write a few words first." },
  { name: "card-footer", path: "/cards/demo-bank-gold", wait: "Send feedback" },
  { name: "admin-feedback", path: "/admin/feedback", wait: "Open feedback" },
  { name: "admin-invites", path: "/admin/invites", wait: "Invite someone" },
];
const pages = set === "r1" ? r1 : set === "f9" ? f9 : set === "f4" ? f4 : set === "f3" ? f3 : set === "f5" || set === "f8" || set === "f10" || set === "f11" || set === "f12" || set === "f7" || set === "f6" ? [] : f2;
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

// F6: the chat empty, answered with a source open, a templated answer and a decline, earlier chats, and paused.
async function f6Screens(page, suffix) {
  const shot = (name, fullPage = true) => page.screenshot({ path: `${out}/${name}-${suffix}.png`, fullPage });
  await page.goto(base + "/ask/chat", { waitUntil: "networkidle" });
  await shot("chat-empty");
  await page.getByRole("button", { name: "Which card for dinner at Starbucks, ₹1,500?" }).click();
  await page.getByText(/Use Demo Bank Gold: it earns/).waitFor();
  await shot("chat-answer");
  await page.getByRole("button", { name: "Source 1, the bank’s words" }).click();
  await page.getByRole("dialog").waitFor();
  await shot("chat-source", false);
  await page.getByRole("dialog").getByRole("button", { name: "Close" }).click();
  await page.getByLabel("Ask a follow-up").fill("Which card for my phone bill?");
  await page.keyboard.press("Enter");
  await page.getByText("Built straight from PointProof").waitFor();
  await page.getByLabel("Ask a follow-up").fill("Should I invest in shares?");
  await page.keyboard.press("Enter");
  await page.getByText("I can only help with credit card rewards").waitFor();
  await shot("chat-template-and-decline");
  await page.goto(base + "/ask/chat", { waitUntil: "networkidle" });
  await page.getByText("Earlier chats").waitFor();
  await shot("chat-earlier");
  await page.request.get(`${MOCK}/__chat-paused`);
  await page.goto(base + "/ask/chat", { waitUntil: "networkidle" });
  await page.getByText("Chat is paused").waitFor();
  await shot("chat-paused");
}

// F5: the Ask screen in each state.
async function f5Screens(page, suffix) {
  const shot = (name, fullPage = true) => page.screenshot({ path: `${out}/${name}-${suffix}.png`, fullPage });
  const compare = async (merchant, amount, category) => {
    await page.goto(base + "/ask", { waitUntil: "networkidle" });
    if (merchant) await page.getByLabel("Shop or website").fill(merchant);
    await page.getByLabel("Amount in rupees").fill(amount);
    if (category) await page.getByLabel(/^Category/).selectOption(category);
    await page.getByRole("button", { name: "Compare my cards" }).click();
  };
  await page.goto(base + "/ask", { waitUntil: "networkidle" });
  await shot("ask-idle");
  await compare(null, "500", "groceries");
  await page.getByText("Add a card to your wallet to compare.").waitFor();
  await shot("ask-no-cards");
  for (const name of ["Demo Bank Gold", "Demo Cashback", "Demo Bank Classic"]) {
    await page.goto(base + "/wallet/add", { waitUntil: "networkidle" });
    await page.getByRole("button", { name: `Add ${name}` }).click();
    await page.waitForURL(/\/wallet$/);
  }
  await compare("Starbucks", "1500");
  await page.getByRole("heading", { name: "Use Demo Bank Gold" }).waitFor();
  await shot("ask-result");
  await page.getByRole("button", { name: /show how this was worked out/ }).click();
  await page.getByRole("dialog").waitFor();
  await shot("ask-proof", false);
  await page.getByRole("dialog").getByRole("button", { name: "Close" }).click();
  await page.getByRole("button", { name: "I paid with Demo Bank Gold" }).click();
  await page.getByText("Recorded.").waitFor();
  await shot("ask-paid");
  await compare("Sharma Sweets", "800");
  await page.getByText("PointProof does not know this shop yet").waitFor();
  await shot("ask-unknown-shop");
}

// F8: the inbox empty, with unread items, one opened, and all read.
async function f8Screens(page, suffix, email) {
  const shot = (name) => page.screenshot({ path: `${out}/${name}-${suffix}.png`, fullPage: true });
  await page.goto(base + "/notifications", { waitUntil: "networkidle" });
  await shot("inbox-empty");
  await page.request.get(`${MOCK}/__notify?email=${encodeURIComponent(email)}`);
  await page.goto(base + "/notifications", { waitUntil: "networkidle" });
  await shot("inbox");
  await page.getByRole("main").getByRole("listitem").first().getByRole("link").click();
  await page.getByRole("link", { name: "Open" }).waitFor();
  await page.waitForLoadState("networkidle");
  await shot("notification");
  await page.goto(base + "/notifications", { waitUntil: "networkidle" });
  await page.getByRole("button", { name: "Mark all as read" }).click();
  await page.getByText("All read").waitFor();
  await shot("inbox-read");
}

// F10: points on a wallet card: none yet, the add form, two lots (one inside 30 days), and an expiry reminder.
async function f10Screens(page, suffix, email) {
  const shot = (name) => page.screenshot({ path: `${out}/${name}-${suffix}.png`, fullPage: true });
  await page.goto(base + "/wallet/add", { waitUntil: "networkidle" });
  await page.getByRole("button", { name: "Add Demo Bank Gold" }).click();
  await page.waitForURL(/\/wallet$/);
  await page.waitForLoadState("networkidle");
  await shot("points-none");
  const add = async (points, date) => {
    await page.getByRole("button", { name: "Add points" }).click();
    await page.getByLabel("Points", { exact: true }).fill(points);
    await page.getByLabel("Expiry date").fill(date);
  };
  await add("12000", "2027-01-29");
  await shot("points-form");
  await page.getByRole("button", { name: "Save points" }).click();
  await page.getByText("12,000 pts").waitFor();
  await add("800", "2026-12-20");
  await page.getByRole("button", { name: "Save points" }).click();
  await page.getByText("800 pts").waitFor();
  await page.waitForLoadState("networkidle");
  await shot("points-lots");
  await page.request.get(`${MOCK}/__notify?email=${encodeURIComponent(email)}&count=1`);
  await page.goto(base + "/notifications", { waitUntil: "networkidle" });
  await page.getByRole("main").getByRole("listitem").first().getByRole("link").click();
  await page.getByRole("link", { name: "Open" }).waitFor();
  await page.waitForLoadState("networkidle");
  await shot("points-reminder");
}

// F11: targets on a wallet card, before and after the anniversary is set.
async function f11Screens(page, suffix) {
  const shot = (name) => page.screenshot({ path: `${out}/${name}-${suffix}.png`, fullPage: true });
  await page.goto(base + "/wallet/add", { waitUntil: "networkidle" });
  await page.getByRole("button", { name: "Add Demo Bank Gold" }).click();
  await page.waitForURL(/\/wallet$/);
  await page.waitForLoadState("networkidle");
  await shot("targets-no-anniversary");
  await page.getByRole("button", { name: "Edit details" }).click();
  await page.getByLabel("Anniversary month").selectOption("4");
  await page.getByLabel("Anniversary year").fill("2025");
  await page.getByRole("button", { name: "Save", exact: true }).click();
  await page.getByText("counting the ₹2,500 fee waived").waitFor();
  await page.waitForLoadState("networkidle");
  await shot("targets");
}

async function f12Screens(page, suffix) {
  const shot = (name) => page.screenshot({ path: `${out}/${name}-${suffix}.png`, fullPage: true });
  await page.goto(base + "/wallet/add", { waitUntil: "networkidle" });
  await page.getByRole("button", { name: "Add Demo Bank Gold" }).click();
  await page.waitForURL(/\/wallet$/);
  await page.goto(base + "/advisor", { waitUntil: "networkidle" });
  await shot("advisor-empty");
  await page.getByRole("button", { name: "Fill in the questionnaire" }).click();
  await page.getByLabel("Other, ₹ a month").fill("20000");
  await shot("questionnaire");
  await page.getByRole("button", { name: "Compare cards" }).click();
  await page.getByText("From your answers to the questionnaire.").waitFor();
  await page.waitForLoadState("networkidle");
  await shot("advisor");
  await page.goto(base + "/wallet", { waitUntil: "networkidle" });
  await page.getByRole("button", { name: "Edit details" }).click();
  await page.getByLabel("Anniversary month").selectOption("1");
  await page.getByLabel("Anniversary year").fill("2025");
  await page.getByRole("button", { name: "Save", exact: true }).click();
  await page.getByText("counting the ₹2,500 fee waived").waitFor();
  await page.getByRole("link", { name: "Keep, downgrade or cancel this card?" }).click();
  await page.getByText("The three choices, a year").waitFor();
  await page.waitForLoadState("networkidle");
  await shot("verdict");
}

// F7: statements list, upload error, report, and a statement that could not be opened.
async function f7Screens(page, suffix) {
  const shot = (name) => page.screenshot({ path: `${out}/${name}-${suffix}.png`, fullPage: true });
  const pdf = (name, text = "%PDF-1.4\n") => ({ name, mimeType: "application/pdf", buffer: Buffer.from(text) });
  await page.goto(base + "/statements", { waitUntil: "networkidle" });
  await shot("no-card");
  await page.goto(base + "/wallet/add", { waitUntil: "networkidle" });
  await page.getByRole("button", { name: "Add Demo Bank Gold" }).click();
  await page.waitForURL(/\/wallet$/);
  await page.goto(base + "/statements", { waitUntil: "networkidle" });
  await shot("empty");
  await page.getByLabel("Statement PDF, up to 10 MB").setInputFiles(pdf("notes.pdf", "not a pdf"));
  await page.getByRole("button", { name: "Upload statement" }).click();
  await page.getByText("file: choose a PDF statement").waitFor();
  await shot("upload-refused");
  await page.getByLabel("Statement PDF, up to 10 MB").setInputFiles(pdf("locked.pdf"));
  await page.getByRole("button", { name: "Upload statement" }).click();
  await page.waitForURL(/\/statements\/\d+$/);
  await page.getByText("The PDF password is wrong.").waitFor();
  await shot("failed");
  await page.goto(base + "/statements", { waitUntil: "networkidle" });
  await page.getByLabel("Statement PDF, up to 10 MB").setInputFiles(pdf("other-bank.pdf"));
  await page.getByRole("button", { name: "Upload statement" }).click();
  await page.waitForURL(/\/statements\/\d+$/);
  await page.getByText("Where the difference is").waitFor();
  await page.waitForLoadState("networkidle");
  await shot("report");
  await page.goto(base + "/statements", { waitUntil: "networkidle" });
  await shot("list");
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
    if (set === "f5") {
      await page.request.get(`${MOCK}/__reset`);
      await signIn(page, `screens-${scheme}-${width}@example.com`);
      await f5Screens(page, `${width}-${scheme}`);
    }
    if (set === "f8") {
      const email = `screens-${scheme}-${width}@example.com`;
      await page.request.get(`${MOCK}/__reset`);
      await signIn(page, email);
      await f8Screens(page, `${width}-${scheme}`, email);
    }
    if (set === "f10") {
      const email = `screens-${scheme}-${width}@example.com`;
      await page.request.get(`${MOCK}/__reset`);
      await signIn(page, email);
      await f10Screens(page, `${width}-${scheme}`, email);
    }
    if (set === "f11") {
      await page.request.get(`${MOCK}/__reset`);
      await signIn(page, `screens-${scheme}-${width}@example.com`);
      await f11Screens(page, `${width}-${scheme}`);
    }
    if (set === "f6") {
      await page.request.get(`${MOCK}/__reset`);
      await signIn(page, `screens-${scheme}-${width}@example.com`);
      await f6Screens(page, `${width}-${scheme}`);
    }
    if (set === "f7") {
      await page.request.get(`${MOCK}/__reset`);
      await signIn(page, `screens-${scheme}-${width}@example.com`);
      await f7Screens(page, `${width}-${scheme}`);
    }
    if (set === "f12") {
      await page.request.get(`${MOCK}/__reset`);
      await signIn(page, `screens-${scheme}-${width}@example.com`);
      await f12Screens(page, `${width}-${scheme}`);
    }
    if (set === "f9" || set === "r1") await page.request.get(`${MOCK}/__reset`);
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
      if (p.click) await page.getByRole("button", { name: p.click }).first().click();
      if (p.wait) await page.getByText(p.wait).first().waitFor();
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
