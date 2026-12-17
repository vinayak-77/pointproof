import type { WalletCard } from "./types";

const MONTHS = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];

export function monthName(m: number): string {
  return MONTHS[m - 1] ?? String(m);
}

export function ordinal(n: number): string {
  const s = n % 100 >= 11 && n % 100 <= 13 ? "th" : ({ 1: "st", 2: "nd", 3: "rd" } as Record<number, string>)[n % 10] ?? "th";
  return `${n}${s}`;
}

export function words(value: string): string {
  return value.replaceAll("_", " ");
}

/** One line of what is set for a wallet card, or what is missing. */
export function settingsLine(c: WalletCard): string[] {
  const parts: string[] = [];
  parts.push(c.statement_day ? `Statement on the ${ordinal(c.statement_day)}` : "Statement day not set");
  if (c.anniversary_month && c.anniversary_year) {
    parts.push(`Card year from ${monthName(c.anniversary_month)} ${c.anniversary_year}`);
  }
  if (c.preferred_redemption) parts.push(`Redeem as ${words(c.preferred_redemption)}`);
  return parts;
}
