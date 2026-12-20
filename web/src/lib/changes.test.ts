import { describe, expect, it } from "vitest";

import { changeTypeWords, isQuiet, materialTypes, readableTerms, ruleChangeWords } from "./changes";

describe("change labels", () => {
  it("names every type and leaves wording-only changes out of the material list", () => {
    expect(changeTypeWords("earn_rate")).toBe("Earn rate");
    expect(changeTypeWords("cosmetic")).toBe("Wording only");
    expect(materialTypes(["fee", "cosmetic", "earn_rate"])).toEqual(["Earn rate", "Fee"]);
    expect(materialTypes(["cosmetic"])).toEqual([]);
  });

  it("describes rule changes and spots versions with nothing to show", () => {
    expect(ruleChangeWords("removed")).toBe("Rule removed");
    const base = { version: 1, published_at: "2026-12-01T00:00:00Z", current: false, change_types: [] };
    expect(isQuiet({ ...base, summaries: [], rules: [] })).toBe(true);
    expect(isQuiet({ ...base, summaries: ["The fee rises."], rules: [] })).toBe(false);
  });
});

describe("readableTerms", () => {
  it("turns table rows into label and value and leaves prose alone", () => {
    expect(readableTerms("| Annual fee | ₹2,500, waived on ₹3,00,000 |")).toBe("Annual fee: ₹2,500, waived on ₹3,00,000");
    expect(readableTerms("| Fee | Joining | Annual |")).toBe("Fee: Joining, Annual");
    expect(readableTerms("Earn 5X on dining.")).toBe("Earn 5X on dining.");
  });
});
