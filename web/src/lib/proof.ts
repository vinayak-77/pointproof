import type { PublicSource } from "./types";

// Groups a published rule set's sources by rule key, so each rule row can open the sentences it came from.
export function sourcesByRule(sources: PublicSource[]): Map<string, PublicSource[]> {
  const byKey = new Map<string, PublicSource[]>();
  for (const s of sources) {
    const list = byKey.get(s.rule_key) ?? [];
    list.push(s);
    byKey.set(s.rule_key, list);
  }
  return byKey;
}

const DAY = 24 * 60 * 60 * 1000;

/** True when the terms were last confirmed more than 30 days before `now` (pointproof-ui "stale terms" state). */
export function isStale(lastCheckedAt: string | null, now: Date): boolean {
  if (!lastCheckedAt) return true;
  return now.getTime() - new Date(lastCheckedAt).getTime() > 30 * DAY;
}

/** The document's host, for a short link label ("demo-bank.example"). */
export function hostOf(url: string): string {
  try {
    return new URL(url).host;
  } catch {
    return url;
  }
}
