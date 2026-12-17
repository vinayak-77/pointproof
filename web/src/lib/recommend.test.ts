import { describe, expect, it } from "vitest";

import { earnedLine, lessLine, stepDelta } from "./recommend";
import type { CardOption } from "./types";

const option = (o: Partial<CardOption>): CardOption =>
  ({ rank: 1, unit: "points", earned: 400, value: 80, redemption_type: "statement_credit", less_than_best: 0, ...o }) as CardOption;

describe("recommend words", () => {
  it("names points and the redemption", () => {
    expect(earnedLine(option({}))).toBe("400 pts as statement credit");
    expect(earnedLine(option({ unit: "cashback" }))).toBe("as cashback");
  });

  it("shows the difference core sent, never one it worked out", () => {
    expect(lessLine(option({ rank: 2, less_than_best: 65 }))).toBe("₹65.00 less");
    expect(lessLine(option({ rank: 2, less_than_best: 0 }))).toBe("Same value");
    expect(lessLine(option({}))).toBe("");
  });

  it("signs step changes in the card's unit", () => {
    expect(stepDelta(option({}), 360)).toBe("+360 pts");
    expect(stepDelta(option({ unit: "cashback" }), -150)).toBe("−₹1.50");
    expect(stepDelta(option({}), 0)).toBe("");
  });
});
