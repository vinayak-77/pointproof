// Words for the inbox. Types arrive in upper case from core-api.
const TYPE: Record<string, string> = {
  DEVALUATION: "Rule change",
  EXPIRY: "Points expiring",
  MILESTONE: "Milestone",
  RENEWAL_VERDICT: "Renewal",
  STATEMENT_READY: "Statement",
};

export function typeWords(type: string): string {
  return TYPE[type] ?? type.toLowerCase().replaceAll("_", " ");
}

/** "3 unread" for screen readers and the page; empty when none. */
export function unreadWords(n: number): string {
  return n <= 0 ? "" : n > 99 ? "99+ unread" : `${n} unread`;
}

/** The short count shown in the navigation: "3", or "99+". */
export function badge(n: number): string {
  return n <= 0 ? "" : n > 99 ? "99+" : String(n);
}

/** Page number from the query string: a whole number from 0, anything else is 0. */
export function pageParam(raw: string | string[] | undefined): number {
  const value = Array.isArray(raw) ? raw[0] : raw;
  const n = Number(value);
  return Number.isInteger(n) && n > 0 ? Math.min(n, 1000) : 0;
}
