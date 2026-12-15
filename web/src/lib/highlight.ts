export type Span = { start: number; end: number; id?: string };
export type Segment = { text: string; marked: boolean; ids: string[] };

/**
 * Splits text into plain and marked segments for the given character spans. Overlapping or touching spans merge;
 * spans outside the text are clipped. Rendered as React text nodes, never as HTML.
 */
export function highlight(text: string, spans: Span[]): Segment[] {
  const clipped = spans
    .map((s) => ({ start: Math.max(0, s.start), end: Math.min(text.length, s.end), ids: s.id ? [s.id] : [] }))
    .filter((s) => s.end > s.start)
    .sort((a, b) => a.start - b.start || a.end - b.end);

  const merged: { start: number; end: number; ids: string[] }[] = [];
  for (const span of clipped) {
    const last = merged[merged.length - 1];
    if (last && span.start <= last.end) {
      last.end = Math.max(last.end, span.end);
      last.ids.push(...span.ids);
    } else {
      merged.push({ ...span, ids: [...span.ids] });
    }
  }

  const segments: Segment[] = [];
  let at = 0;
  for (const span of merged) {
    if (span.start > at) {
      segments.push({ text: text.slice(at, span.start), marked: false, ids: [] });
    }
    segments.push({ text: text.slice(span.start, span.end), marked: true, ids: span.ids });
    at = span.end;
  }
  if (at < text.length || segments.length === 0) {
    segments.push({ text: text.slice(at), marked: false, ids: [] });
  }
  return segments;
}
