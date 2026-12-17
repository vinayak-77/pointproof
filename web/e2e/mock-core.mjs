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

function send(res, code, body) {
  res.writeHead(code, { "Content-Type": "application/json" });
  res.end(body === undefined ? "" : JSON.stringify(body));
}

async function readBody(req) {
  let raw = "";
  for await (const chunk of req) raw += chunk;
  return raw ? JSON.parse(raw) : null;
}

createServer(async (req, res) => {
  const url = new URL(req.url, "http://localhost");
  const path = url.pathname;
  if (path === "/__reset") {
    items = freshItems();
    status = "in_review";
    published = null;
    reports = [freshReport()];
    perClient.clear();
    return send(res, 204);
  }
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
