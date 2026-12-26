import { words } from "@/lib/categories";
import { formatRupeesExact } from "@/lib/format";
import type { AdvisorOption, SpendProfile, Verdict, VerdictChoice } from "@/lib/types";

/** The questionnaire fields, in the order the form shows them. */
export const QUESTIONNAIRE_FIELDS = ["dining", "groceries", "online_shopping", "travel", "fuel", "other"] as const;

export function sourceWords(p: SpendProfile): string {
  if (p.source === "questionnaire") return "From your answers to the questionnaire.";
  if (p.source === "spends") {
    const months = p.months_covered === 1 ? "1 month" : `${p.months_covered} months`;
    return p.months_covered >= 12
      ? "From the spends you recorded in the last 12 months."
      : `From ${months} of recorded spends, scaled to a year.`;
  }
  return "";
}

/** "₹2,400.00 rewards, ₹999 fee waived" — both figures come from core. */
export function feeLine(o: { rewards: number; fee_waived: boolean; annual_fee?: number; fee?: number }): string {
  const fee = o.annual_fee ?? o.fee ?? 0;
  if (fee === 0) return `${formatRupeesExact(o.rewards)} rewards, ${o.fee_waived ? "fee waived" : "no fee"}`;
  return o.fee_waived
    ? `${formatRupeesExact(o.rewards)} rewards, ${formatRupeesExact(fee)} fee waived`
    : `${formatRupeesExact(o.rewards)} rewards, less the ${formatRupeesExact(fee)} fee`;
}

/** The difference from the best wallet card, as core computed it. */
export function gainLine(o: AdvisorOption, bestHeld: string | null): string | null {
  if (o.gain_over_best_held === null || bestHeld === null || o.held) return null;
  if (o.gain_over_best_held > 0) return `${formatRupeesExact(o.gain_over_best_held)} more than ${bestHeld}`;
  if (o.gain_over_best_held < 0) return `${formatRupeesExact(-o.gain_over_best_held)} less than ${bestHeld}`;
  return `The same as ${bestHeld}`;
}

export const CHOICE_TITLES: Record<VerdictChoice["kind"], string> = {
  keep: "Keep",
  downgrade: "Downgrade",
  cancel: "Cancel",
};

export function choiceTitle(c: VerdictChoice): string {
  return c.kind === "downgrade" && c.card ? `Downgrade to ${c.card.name}` : CHOICE_TITLES[c.kind];
}

/** Keep, downgrade (when there is one), cancel: always this order, so the rows do not move about. */
export function choices(v: Verdict): VerdictChoice[] {
  return [v.keep, v.downgrade, v.cancel].filter((c): c is VerdictChoice => c !== null);
}

export function shareWords(share: Record<string, number>): string[] {
  return Object.keys(share).map((k) => words(k));
}
