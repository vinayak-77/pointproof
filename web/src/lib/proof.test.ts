import { describe, expect, it } from "vitest";

import { hostOf, isStale, sourcesByRule } from "./proof";

const src = (rule_key: string, quote: string) => ({ rule_key, quote, url: "https://demo-bank.example/a", fetched_at: "2026-12-01T00:00:00Z" });

describe("sourcesByRule", () => {
  it("keeps every quote of a rule, in order", () => {
    const map = sourcesByRule([src("base", "one"), src("cap", "two"), src("base", "three")]);
    expect(map.get("base")?.map((s) => s.quote)).toEqual(["one", "three"]);
    expect(map.get("cap")).toHaveLength(1);
    expect(map.get("fees")).toBeUndefined();
  });
});

describe("isStale", () => {
  const now = new Date("2026-12-31T00:00:00Z");
  it("is fresh at exactly 30 days and stale after", () => {
    expect(isStale("2026-12-01T00:00:00Z", now)).toBe(false);
    expect(isStale("2026-11-30T23:59:00Z", now)).toBe(true);
  });
  it("treats never checked as stale", () => {
    expect(isStale(null, now)).toBe(true);
  });
});

describe("hostOf", () => {
  it("shows the host, or the text when it is not a URL", () => {
    expect(hostOf("https://demo-bank.example/cards/gold")).toBe("demo-bank.example");
    expect(hostOf("not a url")).toBe("not a url");
  });
});
