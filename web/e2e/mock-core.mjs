// A stand-in for core-api's admin endpoints, for the browser smoke test and screenshots.
// Serves the fictional Demo Bank Gold card from the core-api test fixtures. State lives in memory.
import { readFileSync } from "node:fs";
import { createServer } from "node:http";

const here = new URL("../../core-api/app/src/test/resources/demo-bank/", import.meta.url);
const text = readFileSync(new URL("gold-features.txt", here), "utf8");
const extraction = JSON.parse(readFileSync(new URL("extraction-gold.json", here), "utf8"));
const TOKEN = process.env.ADMIN_API_TOKEN ?? "test-admin-token";
const WEB_TOKEN = process.env.WEB_API_TOKEN ?? "test-web-token";
const PORT = Number(process.env.MOCK_CORE_PORT ?? 4010);
const now = "2026-12-15T09:30:00Z";

const card = { id: 1, slug: "demo-bank-gold", issuer: "Demo Bank", name: "Demo Bank Gold", network: "visa", variant: null, status: "active" };
const doc = { id: 11, url: "https://demo-bank.example/cards/gold/features", kind: "html", fetched_at: now, normalised_text: text };

// The fees quote is deliberately reworded so the screen shows a quote that is not in the document.
const citations = extraction.citations.map((c) =>
  c.rule_key === "fees" ? { ...c, quote: "Annual fee ₹2,500, waived on ₹3 lakh spend" } : c,
);
const sources = citations.map((c, i) => {
  const at = text.indexOf(c.quote);
  return {
    id: 100 + i,
    rule_key: c.rule_key,
    source_document_id: at < 0 ? null : doc.id,
    quote: c.quote,
    char_start: at < 0 ? null : at,
    char_end: at < 0 ? null : at + c.quote.length,
  };
});

function freshItems() {
  const keys = [...new Set(citations.map((c) => c.rule_key))];
  const items = keys.map((k, i) => ({ id: 200 + i, rule_key: k, issue: "new_rule", detail: null, status: "open", reviewer: null }));
  items.push({ id: 299, rule_key: "fees", issue: "quote_mismatch", detail: "Quote not found in the documents", status: "open", reviewer: null });
  return items;
}

let items = freshItems();

// Public card pages (F4): Gold is published as version 1 with the fixture's own quotes; Classic is not verified.
const classic = { slug: "demo-bank-classic", name: "Demo Bank Classic", issuer: "Demo Bank", network: "rupay", variant: null };
const catalogue = [
  { slug: card.slug, name: card.name, issuer: card.issuer, network: card.network, variant: null,
    published_version: 1, published_at: "2026-12-15T10:00:00Z", last_checked_at: "2026-12-16T04:00:00Z" },
  { ...classic, published_version: null, published_at: null, last_checked_at: null },
  { slug: "demo-cashback", name: "Demo Cashback", issuer: "Demo Bank", network: "visa", variant: null,
    published_version: 1, published_at: "2026-12-15T10:00:00Z", last_checked_at: "2026-12-16T04:00:00Z" },
];
const publicRules = {
  version: 1,
  published_at: "2026-12-15T10:00:00Z",
  rules: extraction.rule_set,
  sources: extraction.citations.map((c) => ({ rule_key: c.rule_key, quote: c.quote, url: doc.url, fetched_at: now })),
};
let reports = [];
const freshReport = () => ({
  id: 501, card_slug: card.slug, card_name: card.name, version: 1, rule_set_status: "published", rule_key: "dining-cap",
  note: "The cap looks like 2,000 points on the latest PDF, not 2,500.", status: "open", reviewer: null,
  created_at: "2026-12-16T08:10:00Z", decided_at: null,
});
reports = [freshReport()];
let status = "in_review";
let published = null;
// F9: changes the radar found on the Demo Bank Gold page (2026 -> 2027 terms), and the card's public history.
const freshChanges = () => [
  { id: 801, card_id: 1, card_slug: card.slug, card_name: card.name, section: "Rewards",
    old_text: "Earn 10X Reward Points on dining, capped at 2,500 bonus Reward Points per statement cycle.",
    new_text: "Earn 5X Reward Points on dining, capped at 1,500 bonus Reward Points per statement cycle.",
    change_type: "earn_rate", summary: "Dining drops from 10X to 5X Reward Points and the bonus cap falls from 2,500 to 1,500 points a statement cycle.",
    model: "mock", status: "open", closed_by: null, rule_set_id: null, created_at: "2026-12-19T21:00:00Z" },
  { id: 802, card_id: 1, card_slug: card.slug, card_name: card.name, section: "Fees and charges",
    old_text: "| Annual fee | \u20b92,500, waived on spends of \u20b93,00,000 in a year |",
    new_text: "| Annual fee | \u20b92,500, waived on spends of \u20b95,00,000 in a year |",
    change_type: "fee", summary: "The annual fee waiver now needs \u20b95,00,000 of spends a year instead of \u20b93,00,000.",
    model: "mock", status: "open", closed_by: null, rule_set_id: null, created_at: "2026-12-19T21:00:00Z" },
  { id: 803, card_id: 1, card_slug: card.slug, card_name: card.name, section: "Lounge",
    old_text: null, new_text: "Two complimentary domestic lounge visits each quarter.",
    change_type: "unclassified", summary: null, model: "none", status: "open", closed_by: null, rule_set_id: null,
    created_at: "2026-12-19T21:00:00Z" },
];
let termChanges = freshChanges();
// R1: feedback and invites.
const freshFeedback = () => [
  { id: 901, user_id: 3, user_email: "asha@example.com", page: "/wallet", message: "The add card button is hard to find on my phone.",
    status: "open", closed_by: null, created_at: "2026-12-20T05:10:00Z" },
  { id: 902, user_id: null, user_email: null, page: "/cards/demo-bank-gold", message: "Please add HDFC Infinia.",
    status: "open", closed_by: null, created_at: "2026-12-20T04:00:00Z" },
];
let feedback = freshFeedback();
const freshInvites = () => [
  { email: "asha@example.com", invited_by: "reviewer", note: "College friend", created_at: "2026-12-18T09:00:00Z" },
  { email: "ravi@example.com", invited_by: "reviewer", note: null, created_at: "2026-12-19T09:00:00Z" },
];
let invites = freshInvites();
const histories = {
  [card.slug]: { slug: card.slug, name: card.name, issuer: card.issuer, versions: [
    { version: 2, published_at: "2026-12-20T06:30:00Z", current: true, change_types: ["cosmetic", "earn_rate", "fee"],
      summaries: [
        "Dining drops from 10X to 5X Reward Points and the bonus cap falls from 2,500 to 1,500 points a statement cycle.",
        "The annual fee waiver now needs \u20b95,00,000 of spends a year instead of \u20b93,00,000.",
      ],
      rules: [
        { rule_key: "dining-10x", change: "changed", old_quote: "Earn 10X Reward Points on dining, capped at 2,500 bonus Reward Points per statement cycle.",
          new_quote: "Earn 5X Reward Points on dining, capped at 1,500 bonus Reward Points per statement cycle." },
        { rule_key: "fees", change: "changed", old_quote: "Annual fee \u20b92,500, waived on spends of \u20b93,00,000 in a year",
          new_quote: "Annual fee \u20b92,500, waived on spends of \u20b95,00,000 in a year" },
        { rule_key: "welcome", change: "removed", old_quote: "Demo Lounge membership for one year on spends of \u20b950,000 in the first 90 days.", new_quote: null },
      ] },
    { version: 1, published_at: "2026-12-15T10:00:00Z", current: false, change_types: [], summaries: [], rules: [] },
  ] },
  "demo-cashback": { slug: "demo-cashback", name: "Demo Cashback", issuer: "Demo Bank", versions: [
    { version: 1, published_at: "2026-12-15T10:00:00Z", current: true, change_types: [], summaries: [], rules: [] },
  ] },
  [classic.slug]: { slug: classic.slug, name: classic.name, issuer: classic.issuer, versions: [] },
};
const examples = [
  {
    id: 1,
    name: "Shopping ₹1,500",
    purchase: { category: "shopping", merchant: null, amount: 1500, date: "2026-12-01", channel: "online", international: false },
    state: null,
    expected_units: 40,
    source_note: "4 points per ₹150, features page",
    created_by: "admin",
  },
  {
    id: 2,
    name: "Dining ₹750",
    purchase: { category: "dining", merchant: null, amount: 750, date: "2026-12-02", channel: "offline", international: false },
    state: null,
    expected_units: 200,
    source_note: "10X on dining, features page",
    created_by: "admin",
  },
];

const draft = () => ({
  card,
  id: 7,
  version: 1,
  status,
  rules: extraction.rule_set,
  validation_errors: null,
  not_stated: extraction.not_stated,
  model: "claude-sonnet-5-5",
  prompt_version: "extract_rules.v1",
  items,
  sources,
  documents: [doc],
});

const perClient = new Map();

// Accounts and wallet (F3). Access tokens are unsigned JWT-shaped strings carrying the user id and exp, enough for
// the web app's proxy to read the expiry. refreshCount lets a test see that the proxy refreshed.
let users = new Map(); // email -> {id, email, created_at}
let codes = new Map(); // email -> code
let refreshTokens = new Map(); // token -> {userId, used}
let wallets = new Map(); // userId -> [walletCard]
let accessTtl = 900;
let refreshCount = 0;
let nextId = 1;
let spends = []; // {id, userId, wallet_card_id, ...}
let inbox = []; // {id, userId, type, title, body, link, created_at, read_at}
let lots = []; // {id, userId, wallet_card_id, points, expires_on} (F10)
let profiles = new Map(); // userId -> questionnaire (F12)
let statements = []; // {userId, summary, transactions} (F7)
let chats = []; // {id, userId, title, created_at, updated_at, messages} (F6)
let chatPaused = false;
let chatUsed = new Map(); // userId -> questions today

function resetAccounts() {
  spends = [];
  lots = [];
  profiles = new Map();
  statements = [];
  chats = [];
  chatPaused = false;
  chatUsed = new Map();
  inbox = [];
  users = new Map(); codes = new Map(); refreshTokens = new Map(); wallets = new Map();
  accessTtl = 900; refreshCount = 0; nextId = 1;
}

function b64(o) {
  return Buffer.from(JSON.stringify(o)).toString("base64url");
}

function session(user) {
  const exp = Math.floor(Date.now() / 1000) + accessTtl;
  const access = `${b64({ alg: "none" })}.${b64({ sub: String(user.id), exp })}.mock`;
  const refresh = `r-${user.id}-${Math.random().toString(36).slice(2)}`;
  refreshTokens.set(refresh, { userId: user.id, used: false });
  return {
    access_token: access,
    access_expires_at: new Date(exp * 1000).toISOString(),
    refresh_token: refresh,
    refresh_expires_at: new Date(Date.now() + 30 * 864e5).toISOString(),
    user,
  };
}

function userFrom(req) {
  const h = req.headers.authorization ?? "";
  if (!h.startsWith("Bearer ")) return null;
  try {
    const { sub, exp } = JSON.parse(Buffer.from(h.slice(7).split(".")[1], "base64url").toString());
    if (exp * 1000 < Date.now()) return null;
    return [...users.values()].find((u) => u.id === Number(sub)) ?? null;
  } catch {
    return null;
  }
}

async function authApi(req, res, path) {
  if (req.headers.authorization !== `Bearer ${WEB_TOKEN}`) return send(res, 403, { error: "forbidden", details: [] });
  const body = await readBody(req);
  if (path === "/api/v1/auth/email/start") {
    const email = String(body?.email ?? "").trim().toLowerCase();
    if (!/^[^@\s]+@[^@\s]+\.[^@\s]{2,}$/.test(email)) return send(res, 400, { error: "enter a valid email address", details: ["email"] });
    // R1: the mock treats addresses starting "uninvited" as not on the invite list.
    if (email.startsWith("uninvited")) return send(res, 403, { error: "PointProof is invite-only for now.", details: [] });
    codes.set(email, String(100000 + Math.floor(Math.random() * 900000)));
    return send(res, 202);
  }
  if (path === "/api/v1/auth/email/verify") {
    const email = String(body?.email ?? "").trim().toLowerCase();
    if (!codes.has(email) || codes.get(email) !== body?.code) return send(res, 400, { error: "that code is not right", details: ["4 attempts left"] });
    codes.delete(email);
    if (!users.has(email)) users.set(email, { id: nextId++, email, created_at: now });
    return send(res, 200, session(users.get(email)));
  }
  if (path === "/api/v1/auth/refresh") {
    const t = refreshTokens.get(body?.refresh_token);
    if (t?.used && Date.now() - t.used < 30_000) return send(res, 409, { error: "refresh token was just rotated", details: [] });
    if (!t || t.used) return send(res, 401, { error: "sign in again", details: [] });
    t.used = Date.now();
    refreshCount++;
    const user = [...users.values()].find((u) => u.id === t.userId);
    return send(res, 200, session(user));
  }
  if (path === "/api/v1/auth/logout") {
    refreshTokens.delete(body?.refresh_token);
    return send(res, 204);
  }
  return send(res, 404, { error: "not found", details: [path] });
}

async function meApi(req, res, path) {
  const user = userFrom(req);
  if (!user) return send(res, 401, { error: "sign in again", details: [] });
  const wallet = wallets.get(user.id) ?? [];
  wallets.set(user.id, wallet);
  if (path === "/api/v1/me" && req.method === "GET") return send(res, 200, user);
  if (path === "/api/v1/me" && req.method === "DELETE") {
    users.delete(user.email);
    wallets.delete(user.id);
    return send(res, 204);
  }
  if (path === "/api/v1/me/feedback" && req.method === "POST") {
    const body = await readBody(req);
    if (!String(body?.message ?? "").trim()) return send(res, 400, { error: "message: 1 to 2000 characters", details: [] });
    feedback.unshift({ id: 900 + feedback.length + 10, user_id: user.id, user_email: user.email, page: body.page, message: body.message.trim(), status: "open", closed_by: null, created_at: now });
    return send(res, 201, { id: 1 });
  }
  if (path === "/api/v1/me/wallet" && req.method === "GET") return send(res, 200, wallet);
  if (path.startsWith("/api/v1/me/chat")) return chatApi(req, res, path, user);
  if (path.startsWith("/api/v1/me/statements")) return statementsApi(req, res, path, user, wallet);
  if (path === "/api/v1/me/wallet" && req.method === "POST") {
    const body = await readBody(req);
    const c = catalogue.find((x) => x.slug === body?.card_slug);
    if (!c) return send(res, 404, { error: "card not found", details: [] });
    if (wallet.some((w) => w.card.slug === c.slug)) return send(res, 409, { error: `${c.name} is already in your wallet`, details: [] });
    const item = {
      id: nextId++, card: { slug: c.slug, name: c.name, issuer: c.issuer, network: c.network, published_version: c.published_version },
      nickname: null, statement_day: null, anniversary_month: null, anniversary_year: null, preferred_redemption: null,
      redemption_options: c.published_version ? ["statement_credit"] : [], earns_points: c.slug !== "demo-cashback", added_at: now,
    };
    wallet.push(item);
    return send(res, 201, item);
  }
  const mine = inbox.filter((n) => n.userId === user.id);
  const view = (n) => Object.fromEntries(Object.entries(n).filter(([k]) => k !== "userId"));
  const unread = () => mine.filter((n) => !n.read_at).length;
  if (path === "/api/v1/me/notifications" && req.method === "GET") {
    const page = Number(new URL(req.url, "http://x").searchParams.get("page") ?? 0);
    const sorted = [...mine].sort((a, b) => b.id - a.id);
    const items = sorted.slice(page * 20, page * 20 + 20).map(view);
    return send(res, 200, { items, page, has_more: sorted.length > page * 20 + 20, unread: unread() });
  }
  if (path === "/api/v1/me/notifications/unread-count") return send(res, 200, { unread: unread() });
  if (path === "/api/v1/me/notifications/read-all" && req.method === "POST") {
    const marked = unread();
    mine.forEach((n) => (n.read_at ??= now));
    return send(res, 200, { marked });
  }
  let nm = path.match(/^\/api\/v1\/me\/notifications\/(\d+)(\/read)?$/);
  if (nm) {
    const n = mine.find((x) => x.id === Number(nm[1]));
    if (!n) return send(res, 404, { error: "notification not found", details: [] });
    if (nm[2] && req.method === "POST") n.read_at ??= now;
    return send(res, 200, view(n));
  }
  if (path === "/api/v1/me/recommend" && req.method === "POST") return send(res, 200, recommend(await readBody(req), wallet, user));
  if (path === "/api/v1/me/spends" && req.method === "GET") return send(res, 200, spends.filter((x) => x.userId === user.id));
  if (path === "/api/v1/me/spends" && req.method === "POST") {
    const body = await readBody(req);
    if (!wallet.some((w) => w.id === body.wallet_card_id)) return send(res, 404, { error: "wallet card not found", details: [] });
    const item = { id: nextId++, userId: user.id, ...body, spent_on: "2026-12-17", created_at: now };
    spends.push(item);
    return send(res, 201, item);
  }
  // F10: points lots. Stands in for core, which values points with the engine; here two fixed rates for Gold.
  const lotView = (l) => {
    const w = wallet.find((x) => x.id === l.wallet_card_id);
    const days = Math.round((Date.parse(l.expires_on) - Date.parse(now.slice(0, 10))) / 864e5);
    const gold = w?.card.slug === "demo-bank-gold";
    const values = days < 0 || !gold ? [] : [
      { redemption_key: "flights", type: "partner_portal", rupees: l.points * 0.5, max_points_per_month: null, preferred: false },
      { redemption_key: "cash", type: "statement_credit", rupees: l.points * 0.2, max_points_per_month: null, preferred: w.preferred_redemption === "statement_credit" },
    ];
    const unvalued = days < 0 ? "These points have expired." : gold ? null : "This card's rules are not verified yet, so PointProof cannot value these points.";
    return { id: l.id, wallet_card_id: l.wallet_card_id, card: { slug: w.card.slug, name: w.card.name }, points: l.points,
      expires_on: l.expires_on, days_left: days, expired: days < 0, values, unvalued };
  };
  const myLots = () => lots.filter((l) => l.userId === user.id && wallet.some((w) => w.id === l.wallet_card_id));
  if (path === "/api/v1/me/points" && req.method === "GET") {
    return send(res, 200, myLots().sort((a, b) => a.expires_on.localeCompare(b.expires_on) || a.id - b.id).map(lotView));
  }
  if (path === "/api/v1/me/points" && req.method === "POST") {
    const body = await readBody(req);
    if (!wallet.some((w) => w.id === body.wallet_card_id)) return send(res, 404, { error: "wallet card not found", details: [] });
    const problems = [];
    if (!Number.isInteger(body.points) || body.points <= 0) problems.push("points: a whole number from 1 to 10,00,00,000");
    if (!/^\d{4}-\d{2}-\d{2}$/.test(body.expires_on ?? "") || body.expires_on < now.slice(0, 10)) problems.push(`expires_on: from ${now.slice(0, 10)} to 2036-12-15`);
    if (problems.length) return send(res, 400, { error: "these points are not valid", details: problems });
    const lot = { id: nextId++, userId: user.id, wallet_card_id: body.wallet_card_id, points: body.points, expires_on: body.expires_on };
    lots.push(lot);
    return send(res, 201, lotView(lot));
  }
  const pm = path.match(/^\/api\/v1\/me\/points\/(\d+)$/);
  if (pm && req.method === "DELETE") {
    const at = lots.findIndex((l) => l.id === Number(pm[1]) && l.userId === user.id);
    if (at < 0) return send(res, 404, { error: "points not found", details: [] });
    lots.splice(at, 1);
    return send(res, 204);
  }
  // F11: targets. Stands in for core, which replays recorded spends through the engine; here Gold has fixed
  // progress (₹1,00,000 recorded) and its card-year targets wait for the anniversary, like the real answer.
  if (path === "/api/v1/me/targets" && req.method === "GET") {
    return send(res, 200, wallet.map((w) => targetsFor(w)));
  }
  // F12: profile, advisor and verdict. Core replays a projected year through the engine; the mock answers with
  // the figures the core-api tests check by hand (₹20,000 a month, Gold held).
  if (path === "/api/v1/me/profile" && req.method === "GET") return send(res, 200, profileFor(user));
  if (path === "/api/v1/me/profile" && req.method === "PUT") {
    const body = await readBody(req);
    const problems = QUESTIONS.filter((f) => body[f] != null && !(typeof body[f] === "number" && body[f] >= 0 && body[f] <= 10000000))
      .map((f) => `${f}: rupees a month, from 0 to 1,00,00,000`);
    if (problems.length) return send(res, 400, { error: "this spending is not valid", details: problems });
    profiles.set(user.id, Object.fromEntries(QUESTIONS.map((f) => [f, body[f] ?? 0])));
    return send(res, 200, profileFor(user));
  }
  if (path === "/api/v1/me/profile" && req.method === "DELETE") {
    profiles.delete(user.id);
    return send(res, 200, profileFor(user));
  }
  if (path === "/api/v1/me/advisor" && req.method === "GET") return send(res, 200, adviceFor(user, wallet));
  const vm = path.match(/^\/api\/v1\/me\/wallet\/(\d+)\/verdict$/);
  if (vm && req.method === "GET") {
    const w = wallet.find((x) => x.id === Number(vm[1]));
    if (!w) return send(res, 404, { error: "wallet card not found", details: [] });
    if (!w.card.published_version) return send(res, 400, { error: "this card's rules are not verified yet", details: [] });
    return send(res, 200, verdictFor(user, w, wallet));
  }
  const m = path.match(/^\/api\/v1\/me\/wallet\/(\d+)$/);
  if (m) {
    const at = wallet.findIndex((w) => w.id === Number(m[1]));
    if (at < 0) return send(res, 404, { error: "wallet card not found", details: [] });
    if (req.method === "DELETE") {
      wallet.splice(at, 1);
      return send(res, 204);
    }
    const body = await readBody(req);
    const problems = [];
    if (body.nickname && /\d{12,19}/.test(body.nickname.replace(/[\s.-]/g, ""))) problems.push("nickname: this looks like a card number. PointProof never needs your card number");
    if (body.statement_day != null && (body.statement_day < 1 || body.statement_day > 31)) problems.push("statement_day: 1 to 31");
    if (problems.length) return send(res, 400, { error: "some settings are not valid", details: problems });
    Object.assign(wallet[at], body);
    return send(res, 200, wallet[at]);
  }
  return send(res, 404, { error: "not found", details: [path] });
}

async function publicApi(req, res, path, url) {
  if (path === "/api/v1/cards" && req.method === "GET") {
    const words = (url.searchParams.get("q") ?? "").toLowerCase().split(/\s+/).filter(Boolean);
    return send(res, 200, catalogue.filter((c) => words.every((w) => `${c.issuer} ${c.name}`.toLowerCase().includes(w))));
  }
  let m = path.match(/^\/api\/v1\/cards\/([^/]+)$/);
  if (m && req.method === "GET") {
    const c = catalogue.find((x) => x.slug === m[1]);
    if (!c) return send(res, 404, { error: "card not found", details: [] });
    return send(res, 200, { card: c, published: c.published_version ? publicRules : null });
  }
  if (path === "/api/v1/feedback" && req.method === "POST") {
    const body = await readBody(req);
    if (!String(body?.message ?? "").trim()) return send(res, 400, { error: "message: 1 to 2000 characters", details: [] });
    feedback.unshift({ id: 900 + feedback.length + 10, user_id: null, user_email: null, page: body.page, message: body.message.trim(), status: "open", closed_by: null, created_at: now });
    return send(res, 201, { id: 1 });
  }
  m = path.match(/^\/api\/v1\/cards\/([^/]+)\/changes$/);
  if (m && req.method === "GET") {
    const h = histories[m[1]];
    return h ? send(res, 200, h) : send(res, 404, { error: "card not found", details: [] });
  }
  m = path.match(/^\/api\/v1\/cards\/([^/]+)\/reports$/);
  if (m && req.method === "POST") {
    const body = await readBody(req);
    if (m[1] !== card.slug) return send(res, 404, { error: "card not found", details: [] });
    if (!publicRules.sources.some((s) => s.rule_key === body?.rule_key)) return send(res, 400, { error: "unknown rule", details: [] });
    const trusted = req.headers.authorization === `Bearer ${WEB_TOKEN}`;
    const client = (trusted && req.headers["x-client-ip"]) || "web-server";
    const n = (perClient.get(client) ?? 0) + 1;
    perClient.set(client, n);
    if (n > 5) return send(res, 429, { error: "too many reports, try again later", details: [] });
    const id = 600 + reports.length;
    reports.push({ ...freshReport(), id, rule_key: body.rule_key, note: body.note, created_at: now });
    return send(res, 202, { report_id: id });
  }
  return send(res, 404, { error: "not found", details: [path] });
}

// F7: statements. Upload reads the multipart body as raw text: a file named locked*.pdf fails like a wrong
// password, slow*.pdf takes four seconds, a file without the PDF header is refused like core refuses it, anything else is read at once (core reads
// it in a background job). The transactions and report are canned in core's shape; the real figures come from the
// engine and are tested in core's StatementsIT.
async function statementsApi(req, res, path, user, wallet) {
  const mine = statements.filter((x) => x.userId === user.id);
  if (path === "/api/v1/me/statements" && req.method === "GET") {
    return send(res, 200, [...mine].reverse().map((x) => x.summary));
  }
  if (path === "/api/v1/me/statements" && req.method === "POST") {
    let raw = "";
    for await (const chunk of req) raw += chunk.toString("latin1");
    const field = (name) => raw.match(new RegExp(`name="${name}"\\r\\n\\r\\n([^\\r]*)`))?.[1] ?? "";
    const fileName = raw.match(/name="file"; filename="([^"]*)"/)?.[1] ?? "";
    const w = wallet.find((c) => String(c.id) === field("wallet_card_id"));
    const problems = [];
    if (!w) problems.push("wallet_card_id: a card in your wallet");
    if (!fileName || !raw.includes("%PDF-")) problems.push("file: choose a PDF statement");
    if (problems.length) return send(res, 400, { error: "this statement cannot be uploaded", details: problems });
    const id = nextId++;
    const card = { wallet_card_id: w.id, slug: w.card.slug, name: w.card.name, issuer: w.card.issuer };
    const failed = fileName.startsWith("locked");
    const summary = {
      id, card, status: failed ? "failed" : "ready", layout: failed ? null : "demo-bank", needs_check: fileName.startsWith("other"),
      period_start: failed ? null : "2026-11-01", period_end: failed ? null : "2026-11-30",
      transactions: failed ? 0 : 4, error: failed ? "The PDF password is wrong. Upload the statement again with the right password." : null,
      file_deleted: true, created_at: "2026-12-15T09:30:00Z",
    };
    const t = (n, date, description, amount, kind, category, international = false) => ({
      id: id * 100 + n, line: n, date, description, merchant: kind === "debit" ? description.split(" ")[0].toLowerCase() : null,
      amount, kind, category, category_source: category ? "dictionary" : "unknown", international,
    });
    const transactions = failed ? [] : [
      t(1, "2026-11-03", "SWIGGY BENGALURU", 450, "debit", "food_delivery"),
      t(2, "2026-11-05", "AMAZON PAY INDIA", 1500, "debit", "online_shopping"),
      t(3, "2026-11-10", "PAYMENT RECEIVED THANK YOU", 5000, "credit", null),
      t(4, "2026-11-12", "FOREX AIRBNB USD", 2300.5, "debit", "hotels", true),
    ];
    const st = { userId: user.id, summary, transactions };
    statements.push(st);
    if (fileName.startsWith("slow")) {
      // The worker is still reading: the page has to notice on its own when it is done.
      const ready = { ...summary };
      Object.assign(summary, { status: "parsing", period_start: null, period_end: null, transactions: 0 });
      st.transactions = [];
      setTimeout(() => Object.assign(st, { transactions, summary: ready }), 4000);
    }
    return send(res, 201, summary);
  }
  const m = path.match(/^\/api\/v1\/me\/statements\/(\d+)(\/report|\/transactions\/(\d+))?$/);
  const st = m && mine.find((x) => x.summary.id === Number(m[1]));
  if (!st) return send(res, 404, { error: "statement not found", details: [] });
  if (!m[2] && req.method === "GET") return send(res, 200, { statement: st.summary, transactions: st.transactions });
  if (m[2] === "/report" && req.method === "GET") return send(res, 200, statementReport(st));
  if (m[3] && req.method === "PATCH") {
    const body = await readBody(req);
    const txn = st.transactions.find((x) => x.id === Number(m[3]));
    if (!txn) return send(res, 404, { error: "transaction not found", details: [] });
    if (!body?.category) return send(res, 400, { error: "this category is not valid", details: ["category: required"] });
    Object.assign(txn, { category: body.category, category_source: "user" });
    return send(res, 200, txn);
  }
  return send(res, 405, { error: "method not allowed", details: [] });
}

// F6 chat: answers written by hand, as the AI service's checked answers would arrive (status lines, then one answer).
const CHAT_QUOTA = 30;

function cite(n, ruleKey) {
  const s = publicRules.sources.find((x) => x.rule_key === ruleKey);
  return { n, key: `demo-bank-gold/${ruleKey}`, card: "Demo Bank Gold", quote: s.quote, url: s.url, fetched_at: s.fetched_at };
}

function chatAnswer(question) {
  if (/starbucks|dinner/i.test(question)) {
    return { status: ["Working out what each card earns"], text: "Use Demo Bank Gold: it earns \u20b980.00 here, as 400 Reward Points at \u20b90.20 each [1] [2]. Your Demo Cashback would earn \u20b915.00.",
      citations: [cite(1, "dining-10x"), cite(2, "statement-credit")], outcome: "grounded" };
  }
  if (/annual fee/i.test(question)) {
    return { status: ["Reading the card's rules"], text: "Demo Bank Gold's annual fee is \u20b92,500, and the bank waives it when you spend \u20b93,00,000 in a year [1].",
      citations: [cite(1, "fees")], outcome: "grounded" };
  }
  if (/lounge/i.test(question)) {
    return { status: ["Searching the bank's terms"], text: "The card terms PointProof holds say nothing about airport lounge access, so I cannot tell you whether your cards include it. The bank's own site is the place to check.",
      citations: [], outcome: "grounded" };
  }
  if (/invest|shares|loan/i.test(question)) {
    return { status: [], text: "I can only help with credit card rewards, fees and terms. Ask me which card to use for a purchase.", citations: [], outcome: "declined" };
  }
  return { status: ["Working out what each card earns", "Checking the figures"],
    text: "I could not check a written answer against PointProof's figures, so here is what the rewards engine worked out.\nDemo Bank Gold: \u20b980.00 [1].\nDemo Cashback: \u20b915.00.",
    citations: [cite(1, "dining-10x")], outcome: "template" };
}

async function chatApi(req, res, path, user) {
  const used = chatUsed.get(user.id) ?? 0;
  if (path === "/api/v1/me/chat/status" && req.method === "GET") {
    return send(res, 200, chatPaused
      ? { mode: "form", reason: "Chat is paused for the rest of this month. The best-card form still works.", daily_quota: CHAT_QUOTA, remaining_today: CHAT_QUOTA - used }
      : { mode: "chat", reason: null, daily_quota: CHAT_QUOTA, remaining_today: CHAT_QUOTA - used });
  }
  if (path === "/api/v1/me/chats" && req.method === "GET") {
    return send(res, 200, chats.filter((c) => c.userId === user.id).sort((a, b) => b.id - a.id)
      .map(({ id, title, created_at, updated_at }) => ({ id, title, created_at, updated_at })));
  }
  const one = path.match(/^\/api\/v1\/me\/chats\/(\d+)$/);
  if (one) {
    const c = chats.find((x) => x.id === Number(one[1]) && x.userId === user.id);
    if (!c) return send(res, 404, { error: "conversation not found", details: [] });
    if (req.method === "DELETE") {
      chats = chats.filter((x) => x !== c);
      return send(res, 204);
    }
    return send(res, 200, { id: c.id, title: c.title, messages: c.messages });
  }
  if (path === "/api/v1/me/chat" && req.method === "POST") {
    const body = await readBody(req);
    const message = String(body?.message ?? "").trim();
    if (!message || message.length > 1000) return send(res, 400, { error: "ask a question of 1 to 1000 characters", details: [] });
    if (chatPaused) return send(res, 503, { error: "Chat is paused for the rest of this month. The best-card form still works.", details: [], data: { mode: "form" } });
    if (used >= CHAT_QUOTA) return send(res, 429, { error: "you have asked 30 questions today, the most for one day. The best-card form still works.", details: [] });
    chatUsed.set(user.id, used + 1);
    let c = body.conversation_id ? chats.find((x) => x.id === body.conversation_id && x.userId === user.id) : null;
    if (body.conversation_id && !c) return send(res, 404, { error: "conversation not found", details: [] });
    if (!c) {
      c = { id: 500 + chats.length + 1, userId: user.id, title: message.slice(0, 80), created_at: now, updated_at: now, messages: [] };
      chats.push(c);
    }
    c.messages.push({ id: nextId++, role: "user", text: message, citations: [], outcome: null, created_at: now });
    const a = chatAnswer(message);
    res.writeHead(200, { "Content-Type": "text/event-stream", "Cache-Control": "no-store" });
    const event = (name, data) => res.write(`event: ${name}\ndata: ${JSON.stringify(data)}\n\n`);
    event("conversation", { conversation_id: c.id });
    for (const line of a.status) {
      event("status", { text: line });
      await new Promise((r) => setTimeout(r, 120));
    }
    c.messages.push({ id: nextId++, role: "assistant", text: a.text, citations: a.citations, outcome: a.outcome, created_at: now });
    event("answer", { text: a.text, citations: a.citations, outcome: a.outcome });
    event("done", {});
    return res.end();
  }
  return send(res, 404, { error: "not found", details: [] });
}

function statementReport(st) {
  const s = st.summary;
  const notes = [
    "Each purchase is worked out with the card's current verified rules.",
    "Welcome offers, joining fees and lounge visits are not counted.",
  ];
  const base = { statement_id: s.id, card: s.card, notes };
  if (s.status !== "ready") {
    return { ...base, spent: null, earned: null, best_possible: null, gap: null, summary: null, categories: [], cards: [], lines: [],
      message: "The report is ready once the statement has been read." };
  }
  return {
    ...base, spent: 4250.5, earned: 22.4, best_possible: 42.0, gap: 19.6,
    summary: `${s.card.name} earned \u20b922.40. Using your best card for each purchase would have earned \u20b942.00, \u20b919.60 more.`,
    categories: [
      { category: "hotels", spent: 2300.5, earned: 12.0, best: 22.5, gap: 10.5, best_card: "Demo Cashback" },
      { category: "online_shopping", spent: 1500, earned: 8.0, best: 15.0, gap: 7.0, best_card: "Demo Cashback" },
      { category: "food_delivery", spent: 450, earned: 2.4, best: 4.5, gap: 2.1, best_card: "Demo Cashback" },
    ],
    cards: [
      { wallet_card_id: s.card.wallet_card_id, name: s.card.name, total: 22.4 },
      { wallet_card_id: 0, name: "Demo Cashback", total: 42.0 },
    ],
    lines: [
      { txn_id: s.id * 100 + 1, earned: 2.4, best: 4.5, best_card: "Demo Cashback" },
      { txn_id: s.id * 100 + 2, earned: 8.0, best: 15.0, best_card: "Demo Cashback" },
      { txn_id: s.id * 100 + 4, earned: 12.0, best: 22.5, best_card: "Demo Cashback" },
    ],
    message: null,
  };
}

function send(res, code, body) {
  res.writeHead(code, { "Content-Type": "application/json" });
  res.end(body === undefined ? "" : JSON.stringify(body));
}

async function readBody(req) {
  let raw = "";
  for await (const chunk of req) raw += chunk;
  return raw ? JSON.parse(raw) : null;
}

// F5: a canned answer in core's shape, with the figures core gives for the same purchase in RecommendIT
// (Demo Bank Gold 400 points = ₹80.00 on dining ₹1,500; Demo Cashback 15 points = ₹15.00). The real ranking is
// tested in core; this only drives the screen.
const goldOption = {
  rank: 1, wallet_card_id: 0, card: { slug: "demo-bank-gold", name: "Demo Bank Gold", issuer: "Demo Bank" }, nickname: null,
  rule_version: 1, earned: 400, unit: "points", value: 80.0, redemption_key: "statement-credit", redemption_type: "statement_credit",
  preferred_redemption: false, less_than_best: 0, applied_rule_keys: ["base", "dining-10x"], caps_hit: [], milestones_reached: [],
  explanation: [
    { rule_key: "base", description: "Base earn: 4 points per ₹150 on ₹1,500, so 40 points", delta: 40 },
    { rule_key: "dining-10x", description: "Dining 10x by rule dining-10x: 360 bonus points", delta: 360 },
  ],
  sources: [],
  assumptions: [
    "Your statement date is not set, so statement-cycle limits are counted by calendar month.",
    "No spends recorded on this card since 1 Dec 2026, so its limits are counted from zero.",
  ],
};
const cashbackOption = {
  ...goldOption, rank: 2, card: { slug: "demo-cashback", name: "Demo Cashback", issuer: "Demo Bank" }, earned: 15, value: 15.0,
  redemption_key: "cash", redemption_type: "cashback", less_than_best: 65.0, applied_rule_keys: ["base"],
  explanation: [{ rule_key: "base", description: "Base earn: 1 point per ₹100 on ₹1,500, so 15 points", delta: 15 }],
};
function recommend(body, wallet) {
  const base = { merchant_name: null, merchant_norm: null, category: body.category, category_source: "you", needs_category: false,
    amount: body.amount, channel: body.channel, international: !!body.international, date: "2026-12-17", cards: [], unverified: [] };
  if (!body.category && /sharma/i.test(body.merchant ?? "")) {
    return { ...base, merchant_norm: "sharma-sweets", category: null, category_source: "unknown", needs_category: true,
      reason: "PointProof does not know this merchant yet. Pick its category." };
  }
  const answer = { ...base, category: body.category ?? "dining", category_source: body.category ? "you" : "dictionary",
    merchant_name: body.merchant ? "Starbucks" : null, merchant_norm: body.merchant ? "starbucks" : null };
  const quotes = publicRules.sources.filter((s) => ["base", "dining-10x", "statement-credit"].includes(s.rule_key));
  for (const w of wallet) {
    if (w.card.slug === "demo-bank-gold") answer.cards.push({ ...goldOption, wallet_card_id: w.id, sources: quotes });
    else if (w.card.slug === "demo-cashback") answer.cards.push({ ...cashbackOption, wallet_card_id: w.id });
    else answer.unverified.push({ wallet_card_id: w.id, card: { slug: w.card.slug, name: w.card.name, issuer: w.card.issuer },
      nickname: w.nickname, why: "Its reward rules are not verified yet, so PointProof shows no figure for it." });
  }
  answer.cards.sort((a, b) => a.rank - b.rank);
  if (answer.cards.length === 1) answer.cards[0] = { ...answer.cards[0], rank: 1, less_than_best: 0 };
  answer.reason = wallet.length === 0 ? "Add a card to your wallet to compare."
    : answer.cards.length === 0 ? "None of your cards has verified rules yet, so PointProof cannot compare them."
    : answer.cards.length === 1 ? `${answer.cards[0].card.name} earns \u20b9${answer.cards[0].value.toFixed(2)} here.`
    : "Demo Bank Gold earns \u20b980.00 here, \u20b965.00 more than your Demo Cashback.";
  return answer;
}

createServer(async (req, res) => {
  const url = new URL(req.url, "http://localhost");
  const path = url.pathname;
  if (path === "/__reset") {
    items = freshItems();
    status = "in_review";
    published = null;
    reports = [freshReport()];
    termChanges = freshChanges();
    feedback = freshFeedback();
    invites = freshInvites();
    perClient.clear();
    resetAccounts();
    return send(res, 204);
  }
  if (path === "/__chat-paused") {
    chatPaused = true;
    return send(res, 204);
  }
  if (path === "/__code") return send(res, 200, { code: codes.get(url.searchParams.get("email")) ?? null });
  if (path === "/__short-access") {
    accessTtl = 30;
    return send(res, 204);
  }
  if (path === "/__notify") {
    // Seeds an inbox for a signed-in test user: one milestone, one rule change, one expiry (newest last).
    const user = users.get(url.searchParams.get("email"));
    if (!user) return send(res, 404, {});
    const count = Number(url.searchParams.get("count") ?? 3);
    const samples = [
      { type: "EXPIRY", title: "Demo Bank Gold: 12,000 points expire in 45 days", body: "12,000 points on Demo Bank Gold expire on 29 Jan 2027. Redeemed now they are worth \u20b96,000.00 on the partner portal, or \u20b92,400.00 as statement credit.", link: "/wallet" },
      { type: "DEVALUATION", title: "Demo Bank Gold: dining rate changes on 1 Feb", body: "Dining drops from 10x to 5x from 1 Feb 2027. On your recorded spends this costs you about \u20b9480 a year.", link: "/cards/demo-bank-gold" },
      { type: "MILESTONE", title: "Demo Bank Gold: milestone reached", body: "Your recorded spends on Demo Bank Gold reached \u20b91,50,000 this quarter. The card's terms give Demo Travel voucher worth \u20b91,500.", link: "/cards/demo-bank-gold" },
    ];
    for (let i = 0; i < count; i++) {
      const s = samples[i % samples.length];
      inbox.push({ id: nextId++, userId: user.id, ...s, created_at: new Date(Date.parse(now) + i * 60000).toISOString(), read_at: null });
    }
    return send(res, 204);
  }
  if (path === "/__spends") return send(res, 200, spends);
  if (path === "/__stats") return send(res, 200, { refresh_count: refreshCount });
  if (path.startsWith("/api/v1/auth/")) return authApi(req, res, path);
  if (path === "/api/v1/me" || path.startsWith("/api/v1/me/")) return meApi(req, res, path);
  if (path.startsWith("/api/v1/")) return publicApi(req, res, path, url);
  if (req.headers.authorization !== `Bearer ${TOKEN}`) return send(res, 401, { error: "unauthorised", details: [] });
  const body = req.method === "GET" ? null : await readBody(req);
  const open = items.filter((i) => i.status === "open").length;

  if (path === "/admin/review/drafts" && req.method === "GET") {
    return send(res, 200, status === "in_review"
      ? [{ id: 7, card_id: 1, card_slug: card.slug, card_name: card.name, version: 1, status, open_items: open, created_at: now }]
      : []);
  }
  if (path === "/admin/review/drafts/7" && req.method === "GET") return send(res, 200, draft());
  let m = path.match(/^\/admin\/review\/items\/(\d+)\/(approve|reject)$/);
  if (m) {
    const item = items.find((i) => i.id === Number(m[1]));
    if (!item) return send(res, 404, { error: "review item not found", details: [] });
    if (item.status !== "open") return send(res, 409, { error: "review item is already decided", details: [] });
    if (m[2] === "approve" && item.issue === "new_rule" &&
        items.some((i) => i.rule_key === item.rule_key && i.status === "open" && i.issue === "quote_mismatch")) {
      return send(res, 409, { error: "resolve the quote problems for this rule first", details: ["issue #299"] });
    }
    item.status = m[2] === "approve" ? "approved" : "rejected";
    item.reviewer = body?.reviewer ?? null;
    return send(res, 200, item);
  }
  if (path === "/admin/review/drafts/7/publish") {
    if (open > 0) return send(res, 409, { error: "draft has open review items", details: [], data: { open_item_ids: [] } });
    return send(res, 422, {
      error: "golden examples failed",
      details: [],
      data: { failures: [{ name: "Dining ₹750", expected: 200, actual: 20, explanation: ["base: 4 points per ₹150 → 20"] }] },
    });
  }
  if (path === "/admin/review/drafts/7/reject") {
    status = "rejected";
    return send(res, 200, { id: 7, status });
  }
  if (path === "/admin/review/drafts/7/rules") return send(res, 200, draft());
  if (path === "/admin/cards" && req.method === "GET") {
    return send(res, 200, [{ card, latest_refresh: { id: 3, card_id: 1, status: "done", requested_by: "admin", requested_at: now, extract_job_id: 9 }, published_version: published, open_draft_id: 7 }]);
  }
  if (path === "/admin/cards" && req.method === "POST") {
    const bad = (body?.urls ?? []).filter((u) => !u.url.startsWith("https://demo-bank.example/"));
    if (bad.length) return send(res, 400, { error: "some URLs are not on the allow-list", details: bad.map((u) => u.url) });
    return send(res, 201, { card_id: 1, refresh_id: 4, job_ids: [12] });
  }
  if (path === "/admin/cards/1" && req.method === "GET") {
    return send(res, 200, {
      card,
      sources: [{ id: 5, url: doc.url, kind_hint: "html" }],
      refreshes: [{ id: 3, card_id: 1, status: "done", requested_by: "admin", requested_at: now, extract_job_id: 9 }],
      published_version: published,
      open_draft_id: status === "in_review" ? 7 : null,
    });
  }
  if (path === "/admin/cards/1/golden-examples" && req.method === "GET") return send(res, 200, examples);
  if (path === "/admin/cards/1/golden-examples" && req.method === "POST") {
    const created = { id: examples.length + 1, ...body };
    examples.push(created);
    return send(res, 201, created);
  }
  m = path.match(/^\/admin\/golden-examples\/(\d+)$/);
  if (m && req.method === "DELETE") {
    const at = examples.findIndex((g) => g.id === Number(m[1]));
    if (at >= 0) examples.splice(at, 1);
    return send(res, 204);
  }
  if (path === "/admin/cards/1/refresh") return send(res, 202, { refresh_id: 5, job_ids: [13] });
  if (path === "/admin/jobs" && req.method === "GET") {
    return send(res, 200, [{
      id: 12, type: "terms.fetch", status: "failed", card_id: 1, card_name: card.name,
      url: "https://demo-bank.example/cards/gold/mitc.pdf", attempts: 5, error: "HTTP 503 from demo-bank.example", updated_at: now,
    }]);
  }
  if (path === "/admin/feedback" && req.method === "GET") {
    return send(res, 200, feedback.filter((f) => f.status === (url.searchParams.get("status") ?? "open")));
  }
  m = path.match(/^\/admin\/feedback\/(\d+)\/close$/);
  if (m) {
    const f = feedback.find((x) => x.id === Number(m[1]));
    if (!f) return send(res, 404, { error: "feedback not found", details: [] });
    f.status = "closed";
    f.closed_by = body.reviewer;
    return send(res, 200, f);
  }
  if (path === "/admin/invites" && req.method === "GET") return send(res, 200, { invite_only: true, invites });
  if (path === "/admin/invites" && req.method === "POST") {
    const email = String(body?.email ?? "").trim().toLowerCase();
    if (!/^[^@\s]+@[^@\s]+\.[^@\s]{2,}$/.test(email)) return send(res, 400, { error: "enter a valid email address", details: ["email"] });
    const invite = { email, invited_by: body.invited_by, note: body.note, created_at: now };
    invites = [invite, ...invites.filter((i) => i.email !== email)];
    return send(res, 201, invite);
  }
  m = path.match(/^\/admin\/invites\/(.+)$/);
  if (m && req.method === "DELETE") {
    const email = decodeURIComponent(m[1]);
    if (!invites.some((i) => i.email === email)) return send(res, 404, { error: "invite not found", details: [] });
    invites = invites.filter((i) => i.email !== email);
    return send(res, 204);
  }
  if (path === "/admin/term-changes" && req.method === "GET") {
    const wanted = url.searchParams.get("status") ?? "open";
    return send(res, 200, termChanges.filter((c) => c.status === wanted));
  }
  m = path.match(/^\/admin\/term-changes\/(\d+)\/close$/);
  if (m) {
    const c = termChanges.find((x) => x.id === Number(m[1]));
    if (!c) return send(res, 404, { error: "change not found", details: [] });
    c.status = "closed";
    c.closed_by = body.reviewer;
    return send(res, 200, c);
  }
  if (path === "/admin/reports" && req.method === "GET") return send(res, 200, reports.filter((r) => r.status === "open"));
  m = path.match(/^\/admin\/reports\/(\d+)\/resolve$/);
  if (m) {
    const r = reports.find((x) => x.id === Number(m[1]));
    if (!r) return send(res, 404, { error: "report not found", details: [] });
    if (r.status !== "open") return send(res, 409, { error: "report is already resolved", details: [] });
    r.status = body.outcome === "accepted" ? "approved" : "rejected";
    r.reviewer = body.reviewer;
    return send(res, 200, r);
  }
  if (path === "/admin/jobs/12/retry") return send(res, 200, { id: 12, status: "queued" });
  return send(res, 404, { error: "not found", details: [path] });
}).listen(PORT, () => console.log(`mock core-api on ${PORT}`));

// F11 mock answer for one wallet card.
function targetsFor(w) {
  const card = { slug: w.card.slug, name: w.card.name, issuer: w.card.issuer };
  if (w.card.slug !== "demo-bank-gold") {
    return { wallet_card_id: w.id, card, nickname: w.nickname, targets: [],
      message: "This card's rules are not verified yet, so PointProof cannot track its targets." };
  }
  const blocked = "Set your card anniversary to track this.";
  const hasYear = w.anniversary_month != null;
  const quarter = { key: "quarter-1-5l", kind: "milestone", label: "₹1,50,000 this quarter", rule_key: "quarter-1-5l",
    threshold: 150000, spent: 100000, remaining: 50000, percent: 66, reached: false, period_start: "2026-10-01",
    deadline: "2026-12-31", days_left: 16, reward: "Demo Travel voucher worth ₹1,500", reward_value: 1500,
    worth: { amount: 50000, here: 1766.4, fee_saved: 0, other_card: "Demo Cashback", other: 500, difference: 1266.4,
      text: "Moving ₹50,000 of your usual spending here earns ₹1,266.40 more than Demo Cashback." }, blocked: null };
  const annual = hasYear
    ? { key: "annual-5l", kind: "milestone", label: "₹5,00,000 this card year", rule_key: "annual-5l", threshold: 500000,
      spent: 500000, remaining: 0, percent: 100, reached: true, period_start: "2026-04-01", deadline: "2027-03-31",
      days_left: 106, reward: "10,000 bonus points", reward_value: 2000, worth: null, blocked: null }
    : { key: "annual-5l", kind: "milestone", label: "₹5,00,000 this card year", rule_key: "annual-5l", threshold: 500000,
      spent: null, remaining: null, percent: 0, reached: false, period_start: null, deadline: null, days_left: null,
      reward: "10,000 bonus points", reward_value: 2000, worth: null, blocked };
  const waiver = hasYear
    ? { key: "fee-waiver", kind: "fee_waiver", label: "Annual fee waiver at ₹3,00,000 a card year", rule_key: "fees",
      threshold: 300000, spent: 245000, remaining: 55000, percent: 81, reached: false, period_start: "2026-04-01",
      deadline: "2027-03-31", days_left: 106, reward: "the next annual fee of ₹2,500 waived", reward_value: 2500,
      worth: { amount: 55000, here: 293.2, fee_saved: 2500, other_card: "Demo Cashback", other: 550, difference: 2243.2,
        text: "Moving ₹55,000 of your usual spending here earns ₹2,243.20 more than Demo Cashback, counting the ₹2,500 fee waived." },
      blocked: null }
    : { key: "fee-waiver", kind: "fee_waiver", label: "Annual fee waiver at ₹3,00,000 a card year", rule_key: "fees",
      threshold: 300000, spent: null, remaining: null, percent: 0, reached: false, period_start: null, deadline: null,
      days_left: null, reward: "the next annual fee of ₹2,500 waived", reward_value: 2500, worth: null, blocked };
  return { wallet_card_id: w.id, card, nickname: w.nickname, targets: [annual, quarter, waiver], message: null };
}

// F12 mock answers.
const QUESTIONS = ["dining", "groceries", "online_shopping", "travel", "fuel", "other"];
const ONLINE = new Set(["online_shopping", "travel"]);

function profileFor(user) {
  const q = profiles.get(user.id);
  let lines;
  let source;
  if (q) {
    source = "questionnaire";
    lines = QUESTIONS.filter((f) => q[f] > 0).map((f) => ({ category: f, channel: ONLINE.has(f) ? "online" : "offline", monthly: q[f], yearly: q[f] * 12 }));
  } else {
    source = "spends";
    const by = new Map();
    for (const s of spends.filter((x) => x.userId === user.id)) by.set(s.category, (by.get(s.category) ?? 0) + s.amount);
    lines = [...by].map(([category, amount]) => ({ category, channel: "offline", monthly: amount, yearly: amount * 12 }));
  }
  lines.sort((a, b) => b.yearly - a.yearly || a.category.localeCompare(b.category));
  if (lines.length === 0) source = "none";
  return { source, months_covered: source === "spends" ? 1 : 0, lines, yearly_total: lines.reduce((t, l) => t + l.yearly, 0),
    questionnaire: q ?? null };
}

const NOTES = ["Joining fees, welcome offers and first-year benefits are not counted.",
  "Points are valued at each card's cash-like redemption.",
  "This is information from the banks' published terms, not financial advice."];

function adviceFor(user, wallet) {
  const profile = profileFor(user);
  if (profile.lines.length === 0) {
    return { profile, cards: [], best_held: null, best_held_net: null, summary: null, notes: NOTES,
      message: "Record a few spends or fill in the questionnaire to compare cards." };
  }
  const held = new Set(wallet.map((w) => w.card.slug));
  const ref = (slug, name) => ({ slug, name, issuer: "Demo Bank" });
  const rows = [
    { card: ref("demo-cashback", "Demo Cashback"), rewards: 2400, annual_fee: 999, fee_waived: true, net: 2400 },
    { card: ref("demo-percent-back", "Demo Percent Back"), rewards: 2400, annual_fee: 999, fee_waived: true, net: 2400 },
    { card: ref("demo-bank-gold", "Demo Bank Gold"), rewards: 1276.8, annual_fee: 2500, fee_waived: false, net: -1223.2 },
  ];
  const best = rows.find((r) => held.has(r.card.slug)) ?? null;
  const cards = rows.map((r, i) => ({ rank: i + 1, ...r, held: held.has(r.card.slug),
    gain_over_best_held: best ? Number((r.net - best.net).toFixed(2)) : null }));
  const top = cards[0];
  const summary = !best ? "Demo Cashback is worth the most for your spending: ₹2,400.00 a year after fees."
    : top.held ? "You already hold the best card for your spending: Demo Cashback, worth ₹2,400.00 a year after fees."
    : "Demo Cashback is worth ₹2,400.00 a year after fees, ₹3,623.20 more than Demo Bank Gold, your best card now.";
  return { profile, cards, best_held: best?.card.name ?? null, best_held_net: best?.net ?? null, summary, notes: NOTES, message: null };
}

const DISCLAIMER = "This is information from the banks' published terms and your spending, not financial advice.";

function verdictFor(user, w, wallet) {
  const card = { slug: w.card.slug, name: w.card.name, issuer: w.card.issuer };
  // Mock "now" is 15 Dec 2026, so the next anniversary (the 1st of its month) is always in 2027.
  const anniversary = w.anniversary_month ? `2027-${String(w.anniversary_month).padStart(2, "0")}-01` : null;
  if (profileFor(user).lines.length === 0) {
    return { wallet_card_id: w.id, card, verdict: null, keep: null, downgrade: null, cancel: null, share: {}, reason: null,
      sources: [], anniversary, disclaimer: DISCLAIMER, message: "Record a few spends or fill in the questionnaire to see a verdict." };
  }
  const other = wallet.find((x) => x.id !== w.id && x.card.published_version);
  const keep = { kind: "keep", card, rewards: 6384, fee: 2500, fee_waived: false, net: 3884, detail: "On dining, ₹2,40,000 a year." };
  const downgrade = { kind: "downgrade", card: { slug: "demo-percent-back", name: "Demo Percent Back", issuer: "Demo Bank" },
    rewards: 14400, fee: 0, fee_waived: true, net: 14400, detail: "The same spending on Demo Percent Back." };
  const cancel = other
    ? { kind: "cancel", card: null, rewards: 2400, fee: 0, fee_waived: false, net: 2400, detail: `This spending moves to ${other.card.name}.` }
    : { kind: "cancel", card: null, rewards: 0, fee: 0, fee_waived: false, net: 0,
      detail: "You hold no other card with verified rules, so this spending would earn nothing." };
  return { wallet_card_id: w.id, card, verdict: "downgrade", keep, downgrade, cancel, share: { dining: 240000 },
    reason: "Downgrade to Demo Percent Back: worth ₹14,400.00 a year on the same spending, ₹10,516.00 more than keeping it.",
    sources: publicRules.sources.filter((s) => ["base", "fees"].includes(s.rule_key)), anniversary, disclaimer: DISCLAIMER, message: null };
}
