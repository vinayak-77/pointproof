import type { ChangeType, RuleChange, TermsVersion } from "./types";

// F9: words for the radar's change labels, shared by the admin list and the public history page.
const WORDS: Record<ChangeType, string> = {
  earn_rate: "Earn rate",
  cap: "Cap",
  exclusion: "Exclusion",
  fee: "Fee",
  milestone: "Milestone",
  redemption: "Redemption",
  cosmetic: "Wording only",
  unclassified: "Not labelled",
};

export function changeTypeWords(type: ChangeType): string {
  return WORDS[type] ?? type;
}

/** The labels that matter to a cardholder, in a fixed order; wording-only changes are left out. */
export function materialTypes(types: ChangeType[]): string[] {
  const order: ChangeType[] = ["earn_rate", "cap", "exclusion", "fee", "milestone", "redemption", "unclassified"];
  return order.filter((t) => types.includes(t)).map(changeTypeWords);
}

const RULE_WORDS: Record<RuleChange["change"], string> = {
  added: "New rule",
  removed: "Rule removed",
  changed: "Rule changed",
};

export function ruleChangeWords(change: RuleChange["change"]): string {
  return RULE_WORDS[change];
}

/** A version with nothing a person can read about it: the first one, or one published without listed changes. */
export function isQuiet(version: TermsVersion): boolean {
  return version.summaries.length === 0 && version.rules.length === 0;
}

/** A changed table row ("| Annual fee | ₹2,500 |") reads as "Annual fee: ₹2,500"; other text is unchanged. */
export function readableTerms(text: string): string {
  return text
    .split("\n")
    .map((line) => {
      const t = line.trim();
      if (!t.startsWith("|")) return line;
      const cells = t.replace(/^\|/, "").replace(/\|$/, "").split("|").map((c) => c.trim()).filter(Boolean);
      return cells.length === 0 ? "" : cells.length === 1 ? cells[0] : `${cells[0]}: ${cells.slice(1).join(", ")}`;
    })
    .join("\n");
}
