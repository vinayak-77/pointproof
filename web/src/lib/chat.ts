import type { ChatOutcome } from "./types";

// F6 chat helpers: reading the Server-Sent Events of a turn, and placing citation numbers in an answer.

export type SseEvent = { event: string; data: unknown };

/** Splits a growing SSE buffer into whole events and the unfinished rest. */
export function parseSse(buffer: string): { events: SseEvent[]; rest: string } {
  const events: SseEvent[] = [];
  const normalised = buffer.replace(/\r\n/g, "\n");
  const blocks = normalised.split("\n\n");
  const rest = blocks.pop() ?? "";
  for (const block of blocks) {
    let event = "message";
    const data: string[] = [];
    for (const line of block.split("\n")) {
      if (line.startsWith("event:")) event = line.slice(6).trim();
      else if (line.startsWith("data:")) data.push(line.slice(5).trimStart());
    }
    if (data.length === 0) continue;
    try {
      events.push({ event, data: JSON.parse(data.join("\n")) });
    } catch {
      // A malformed event is skipped; the turn still ends with its answer or the fallback.
    }
  }
  return { events, rest };
}

export type Segment = { kind: "text"; text: string } | { kind: "cite"; n: number };

/** "Use Gold [1] [2]." becomes text and citation segments; numbers without a citation stay text. */
export function segments(text: string, known: Set<number>): Segment[] {
  const out: Segment[] = [];
  let last = 0;
  for (const m of text.matchAll(/\s?\[(\d{1,2})\]/g)) {
    const n = Number(m[1]);
    if (!known.has(n)) continue;
    const at = m.index ?? 0;
    if (at > last) out.push({ kind: "text", text: text.slice(last, at) });
    out.push({ kind: "cite", n });
    last = at + m[0].length;
  }
  if (last < text.length) out.push({ kind: "text", text: text.slice(last) });
  return out;
}

/** A line under an answer that did not come straight from the model's checked reply. */
export function outcomeNote(outcome: ChatOutcome | null): string | null {
  switch (outcome) {
    case "template":
    case "limited":
      return "Built straight from PointProof's figures, because a written answer could not be checked.";
    case "error":
      return "Nothing was worked out for this question.";
    default:
      return null;
  }
}

export function remainingWords(n: number): string {
  if (n <= 0) return "No questions left today";
  return n === 1 ? "1 question left today" : `${n} questions left today`;
}
