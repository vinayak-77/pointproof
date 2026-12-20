import { describe, expect, it } from "vitest";

import { choices, feeLine, gainLine, sourceWords } from "@/lib/advisor";
import type { AdvisorOption, SpendProfile, Verdict, VerdictChoice } from "@/lib/types";

const option = (o: Partial<AdvisorOption>): AdvisorOption => ({
  rank: 1, card: { slug: "demo-cashback", name: "Demo Cashback", issuer: "Demo Bank" }, held: false, rewards: 2400,
  annual_fee: 999, fee_waived: true, net: 2400, gain_over_best_held: 3623.2, ...o,
});

describe("advisor words", () => {
  it("says where the profile came from", () => {
    const p: SpendProfile = { source: "spends", months_covered: 3, lines: [], yearly_total: 0, questionnaire: null };
    expect(sourceWords(p)).toBe("From 3 months of recorded spends, scaled to a year.");
    expect(sourceWords({ ...p, months_covered: 12 })).toBe("From the spends you recorded in the last 12 months.");
    expect(sourceWords({ ...p, source: "questionnaire" })).toBe("From your answers to the questionnaire.");
  });

  it("states the fee and the gain over the best card held, never computing them", () => {
    expect(feeLine(option({}))).toBe("₹2,400.00 rewards, ₹999.00 fee waived");
    expect(feeLine(option({ fee_waived: false, annual_fee: 2500, rewards: 1276.8 }))).toBe(
      "₹1,276.80 rewards, less the ₹2,500.00 fee",
    );
    expect(gainLine(option({}), "Demo Bank Gold")).toBe("₹3,623.20 more than Demo Bank Gold");
    expect(gainLine(option({ gain_over_best_held: -10 }), "Demo Bank Gold")).toBe("₹10.00 less than Demo Bank Gold");
    expect(gainLine(option({ held: true }), "Demo Bank Gold")).toBeNull();
  });

  it("keeps the verdict rows in a fixed order and skips a missing downgrade", () => {
    const c = (kind: VerdictChoice["kind"]): VerdictChoice => ({ kind, card: null, rewards: 0, fee: 0, fee_waived: false, net: 0, detail: "" });
    const v = { keep: c("keep"), downgrade: null, cancel: c("cancel") } as unknown as Verdict;
    expect(choices(v).map((x) => x.kind)).toEqual(["keep", "cancel"]);
  });
});
