import { describe, expect, it } from "vitest";

import { outcomeNote, parseSse, remainingWords, segments } from "./chat";

describe("parseSse", () => {
  it("returns whole events and keeps the unfinished rest", () => {
    const { events, rest } = parseSse(
      'event: status\ndata: {"text": "Checking your wallet"}\n\nevent: answer\ndata: {"text": "Use',
    );
    expect(events).toEqual([{ event: "status", data: { text: "Checking your wallet" } }]);
    expect(rest).toBe('event: answer\ndata: {"text": "Use');
  });

  it("reads CRLF line ends and skips malformed data", () => {
    const { events } = parseSse('event: done\r\ndata: {}\r\n\r\nevent: x\ndata: {oops\n\n');
    expect(events).toEqual([{ event: "done", data: {} }]);
  });
});

describe("segments", () => {
  it("turns known citation numbers into chips and leaves other brackets as text", () => {
    expect(segments("Use Gold [1] [2]. See [9].", new Set([1, 2]))).toEqual([
      { kind: "text", text: "Use Gold" },
      { kind: "cite", n: 1 },
      { kind: "cite", n: 2 },
      { kind: "text", text: ". See [9]." },
    ]);
  });
});

describe("words", () => {
  it("explains fallback answers and counts questions", () => {
    expect(outcomeNote("grounded")).toBeNull();
    expect(outcomeNote("template")).toMatch(/straight from PointProof/);
    expect(remainingWords(0)).toBe("No questions left today");
    expect(remainingWords(1)).toBe("1 question left today");
    expect(remainingWords(28)).toBe("28 questions left today");
  });
});
