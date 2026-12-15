import { describe, expect, it } from "vitest";

import { highlight } from "./highlight";

const TEXT = "Earn 4 Reward Points per ₹150 spent. Dining earns 10X.";

describe("highlight", () => {
  it("marks one span", () => {
    expect(highlight(TEXT, [{ start: 0, end: 4 }])).toEqual([
      { text: "Earn", marked: true, ids: [] },
      { text: TEXT.slice(4), marked: false, ids: [] },
    ]);
  });

  it("marks two separate spans", () => {
    const segments = highlight(TEXT, [
      { start: 37, end: 43, id: "b" },
      { start: 0, end: 4, id: "a" },
    ]);
    expect(segments.filter((s) => s.marked).map((s) => [s.text, s.ids])).toEqual([
      ["Earn", ["a"]],
      ["Dining", ["b"]],
    ]);
    expect(segments.map((s) => s.text).join("")).toBe(TEXT);
  });

  it("merges overlapping spans", () => {
    const segments = highlight(TEXT, [
      { start: 0, end: 10, id: "a" },
      { start: 5, end: 20, id: "b" },
    ]);
    expect(segments[0]).toEqual({ text: TEXT.slice(0, 20), marked: true, ids: ["a", "b"] });
    expect(segments).toHaveLength(2);
  });

  it("handles a span at the end of the text", () => {
    const segments = highlight(TEXT, [{ start: TEXT.length - 4, end: TEXT.length + 10 }]);
    expect(segments.at(-1)).toEqual({ text: "10X.", marked: true, ids: [] });
    expect(segments.map((s) => s.text).join("")).toBe(TEXT);
  });

  it("returns the whole text unmarked for no spans", () => {
    expect(highlight(TEXT, [])).toEqual([{ text: TEXT, marked: false, ids: [] }]);
    expect(highlight("", [])).toEqual([{ text: "", marked: false, ids: [] }]);
  });
});
