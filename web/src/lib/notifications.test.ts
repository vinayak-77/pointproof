import { describe, expect, it } from "vitest";

import { badge, pageParam, typeWords, unreadWords } from "./notifications";

describe("notification words", () => {
  it("names types and counts", () => {
    expect(typeWords("MILESTONE")).toBe("Milestone");
    expect(typeWords("SOMETHING_NEW")).toBe("something new");
    expect(unreadWords(0)).toBe("");
    expect(unreadWords(3)).toBe("3 unread");
    expect(badge(120)).toBe("99+");
  });

  it("reads only sensible page numbers", () => {
    expect(pageParam("2")).toBe(2);
    expect(pageParam(["1", "5"])).toBe(1);
    expect(pageParam("-1")).toBe(0);
    expect(pageParam("abc")).toBe(0);
    expect(pageParam(undefined)).toBe(0);
  });
});
