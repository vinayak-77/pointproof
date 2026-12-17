import { formatNumber, formatRupeeAmount } from "./format";
import type { Json } from "./types";

export type RuleRow = { key: string; block: string; summary: string };

type Obj = { [key: string]: Json };

const PERIODS: Record<string, string> = {
  statement_cycle: "per statement cycle",
  calendar_month: "per calendar month",
  calendar_quarter: "per calendar quarter",
  card_year: "per card year",
  card_setup_window: "within the setup window",
};

function obj(v: Json | undefined): Obj {
  return v && typeof v === "object" && !Array.isArray(v) ? v : {};
}

function list(v: Json | undefined): Obj[] {
  return Array.isArray(v) ? v.map(obj) : [];
}

function words(v: Json | undefined): string {
  return Array.isArray(v) ? v.map((x) => String(x).replaceAll("_", " ")).join(", ") : "";
}

export function condition(when: Json | undefined): string {
  const w = obj(when);
  const parts: string[] = [];
  if (w.categories) parts.push(words(w.categories));
  if (w.merchants) parts.push(`at ${words(w.merchants)}`);
  if (w.channels) parts.push(words(w.channels));
  if (w.international === true) parts.push("international");
  if (w.international === false) parts.push("domestic");
  if (typeof w.min_amount === "number") parts.push(`from ${formatRupeeAmount(w.min_amount)}`);
  if (w.any) parts.push(`any of: ${list(w.any).map((l) => condition(l)).join("; ")}`);
  if (w.not) parts.push(`except ${condition(w.not)}`);
  return parts.join(", ") || "all purchases";
}

function earnText(e: Obj): string {
  if (e.type === "points_per_amount") {
    return `${formatNumber(Number(e.points))} points per ${formatRupeeAmount(Number(e.per_amount))}`;
  }
  if (e.type === "percent") return `${formatNumber(Number(e.percent))}% back`;
  if (e.type === "multiplier") return `${formatNumber(Number(e.factor))}x the base rate`;
  return JSON.stringify(e);
}

function reward(r: Obj): string {
  if (r.type === "bonus") return `${formatNumber(Number(r.amount))} bonus`;
  if (r.type === "voucher") return `${String(r.description)}, worth ${formatRupeeAmount(Number(r.value))}`;
  return String(r.description ?? "");
}

/** One readable row per rule key, in the order the reviewer approves them. Values are shown as written. */
export function describeRules(rules: Obj): RuleRow[] {
  const rows: RuleRow[] = [];
  const earn = obj(rules.earn);
  if (earn.key) rows.push({ key: String(earn.key), block: "Base earn", summary: earnText(earn) });
  for (const a of list(rules.accelerators)) {
    const cap = a.cap ? `, cap ${String(a.cap)}` : "";
    rows.push({ key: String(a.key), block: "Accelerator", summary: `${earnText(obj(a.earn))} on ${condition(a.when)}${cap}` });
  }
  for (const c of list(rules.caps)) {
    const scope = c.applies_to === "bonus_only" ? "bonus only" : "all earning";
    const when = c.when ? `, ${condition(c.when)}` : "";
    rows.push({
      key: String(c.key),
      block: "Cap",
      summary: `${formatNumber(Number(c.limit))} ${PERIODS[String(c.period)] ?? String(c.period)}, ${scope}${when}`,
    });
  }
  for (const x of list(rules.exclusions)) {
    const from = x.excludes_from ? words(x.excludes_from) : "earn and milestones";
    rows.push({ key: String(x.key), block: "Exclusion", summary: `${condition(x.when)}, removed from ${from}` });
  }
  for (const m of list(rules.milestones)) {
    const period = PERIODS[String(m.period)] ?? String(m.period);
    const days = typeof m.window_days === "number" ? ` of ${m.window_days} days` : "";
    rows.push({
      key: String(m.key),
      block: "Milestone",
      summary: `Spend ${formatRupeeAmount(Number(m.spend_threshold))} ${period}${days}: ${reward(obj(m.reward))}`,
    });
  }
  for (const r of list(rules.redemption)) {
    rows.push({
      key: String(r.key),
      block: "Redemption",
      summary: `${words([String(r.type)])} at ${formatRupeeAmount(Number(r.value_per_point))} a point`,
    });
  }
  const fees = obj(rules.fees);
  if (fees.key) {
    const waiver = typeof fees.waiver_spend === "number" ? `, waived from ${formatRupeeAmount(fees.waiver_spend)} spend` : ", no waiver";
    rows.push({ key: String(fees.key), block: "Fees", summary: `Annual fee ${formatRupeeAmount(Number(fees.annual_fee))}${waiver}` });
  }
  for (const n of list(rules.not_modelled)) {
    rows.push({ key: String(n.key), block: "Not calculated", summary: String(n.reason ?? "") });
  }
  return rows;
}
