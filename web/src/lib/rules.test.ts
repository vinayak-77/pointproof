import { describe, expect, it } from "vitest";

import { describeRules } from "./rules";

describe("describeRules", () => {
  it("lists every rule key with a readable summary", () => {
    const rows = describeRules({
      earn: { key: "base", type: "points_per_amount", points: 4, per_amount: 150, rounding: "floor_per_txn" },
      accelerators: [{ key: "dining-10x", when: { categories: ["dining"] }, earn: { type: "multiplier", factor: 10 }, cap: "dining-cap" }],
      caps: [{ key: "dining-cap", limit: 2500, period: "statement_cycle", applies_to: "bonus_only" }],
      fees: { key: "fees", annual_fee: 2500, waiver_spend: 300000 },
    });
    expect(rows.map((r) => r.key)).toEqual(["base", "dining-10x", "dining-cap", "fees"]);
    expect(rows[0].summary).toBe("4 points per ₹150");
    expect(rows[1].summary).toBe("10x the base rate on dining, cap dining-cap");
    expect(rows[2].summary).toBe("2,500 per statement cycle, bonus only");
    expect(rows[3].summary).toBe("Annual fee ₹2,500, waived from ₹3,00,000 spend");
  });
});
