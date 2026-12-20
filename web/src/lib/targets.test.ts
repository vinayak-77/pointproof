import { describe, expect, it } from "vitest";

import { deadlineNear, deadlineWords, ordered } from "./targets";
import type { Target } from "./types";

const base: Target = {
  key: "q",
  kind: "milestone",
  label: "₹1,50,000 this quarter",
  rule_key: "q",
  threshold: 150000,
  spent: 100000,
  remaining: 50000,
  percent: 66,
  reached: false,
  period_start: "2026-10-01",
  deadline: "2026-12-31",
  days_left: 11,
  reward: "Demo Travel voucher worth ₹1,500",
  reward_value: 1500,
  worth: null,
  blocked: null,
};

describe("targets", () => {
  it("says how long is left", () => {
    expect(deadlineWords(base)).toBe("11 days left, until 31 Dec 2026");
    expect(deadlineWords({ ...base, days_left: 1 })).toBe("Ends tomorrow, 31 Dec 2026");
    expect(deadlineWords({ ...base, reached: true })).toBe("Reached. This period ends on 31 Dec 2026");
    expect(deadlineWords({ ...base, deadline: null, days_left: null })).toBe("");
  });

  it("marks deadlines within 30 days unless reached", () => {
    expect(deadlineNear(base)).toBe(true);
    expect(deadlineNear({ ...base, days_left: 45 })).toBe(false);
    expect(deadlineNear({ ...base, reached: true })).toBe(false);
  });

  it("puts targets waiting for an anniversary last", () => {
    const blocked = { ...base, key: "b", blocked: "Set your card anniversary to track this." };
    expect(ordered([blocked, base]).map((t) => t.key)).toEqual(["q", "b"]);
  });
});
