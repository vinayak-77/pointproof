import { describe, expect, it } from "vitest";

import { categoryWords, periodWords, statusWords } from "./statements";

describe("statements", () => {
  it("names the period, or the upload date before it is read", () => {
    expect(periodWords({ period_start: "2026-11-01", period_end: "2026-11-30", created_at: "2026-12-02T10:00:00Z" })).toBe(
      "1 Nov 2026 to 30 Nov 2026",
    );
    expect(periodWords({ period_start: null, period_end: null, created_at: "2026-12-02T10:00:00Z" })).toBe(
      "Uploaded 2 Dec 2026",
    );
  });

  it("says what state a statement is in", () => {
    expect(statusWords({ status: "parsing", transactions: 0, error: null, needs_check: false })).toMatch(/^Reading/);
    expect(statusWords({ status: "failed", transactions: 0, error: "The PDF password is wrong.", needs_check: false })).toBe(
      "The PDF password is wrong.",
    );
    expect(statusWords({ status: "ready", transactions: 1, error: null, needs_check: false })).toBe("1 transaction");
    expect(statusWords({ status: "ready", transactions: 12, error: null, needs_check: true })).toBe(
      "12 transactions, please check them",
    );
  });

  it("says where a category came from", () => {
    expect(categoryWords({ category: "food_delivery", category_source: "dictionary" })).toBe("Food delivery");
    expect(categoryWords({ category: "dining", category_source: "user" })).toBe("Dining, set by you");
    expect(categoryWords({ category: null, category_source: "unknown" })).toBe("Not sorted");
  });
});
