import { formatPoints, formatRupeesExact } from "./format";
import type { CardOption } from "./types";

// Words around the engine's figures on the Ask screen. No arithmetic: every number is shown as core sent it.

const REDEMPTION: Record<string, string> = {
  statement_credit: "as statement credit",
  cashback: "as cashback",
  partner_portal: "on the partner portal",
  air_miles: "as air miles",
  vouchers: "as vouchers",
};

export function redemptionWords(type: string): string {
  return REDEMPTION[type] ?? `as ${type.replaceAll("_", " ")}`;
}

/** "400 pts as statement credit", or "as cashback" for a cashback card (its value is the figure itself). */
export function earnedLine(o: CardOption): string {
  if (o.unit === "cashback") return redemptionWords("cashback");
  return `${formatPoints(o.earned)} ${redemptionWords(o.redemption_type)}`;
}

/** "₹65.00 less", from core's less_than_best. Empty for the winner and for a tie. */
export function lessLine(o: CardOption): string {
  return o.less_than_best > 0 ? `${formatRupeesExact(o.less_than_best)} less` : o.rank > 1 ? "Same value" : "";
}

export function categorySourceWords(source: string): string {
  return (
    { you: "the category you picked", dictionary: "PointProof's merchant list", admin: "a PointProof correction", llm: "PointProof's merchant model" } as Record<string, string>
  )[source] ?? "";
}

/** A step's change in the card's own unit: points, or paise of cashback. */
export function stepDelta(o: CardOption, delta: number): string {
  if (delta === 0) return "";
  const sign = delta > 0 ? "+" : "−";
  const abs = Math.abs(delta);
  return o.unit === "points" ? `${sign}${formatPoints(abs)}` : `${sign}${formatRupeesExact(abs / 100)}`;
}
