import { words } from "./categories";
import { formatDate } from "./format";
import type { StatementSummary, StatementTxn } from "./types";

/** "1 Nov to 30 Nov 2026", or the upload date while the period is not read yet. */
export function periodWords(s: Pick<StatementSummary, "period_start" | "period_end" | "created_at">): string {
  if (s.period_start && s.period_end) return `${formatDate(s.period_start)} to ${formatDate(s.period_end)}`;
  return `Uploaded ${formatDate(s.created_at)}`;
}

/** The status line under a statement. A failed one shows core's message for the user. */
export function statusWords(s: Pick<StatementSummary, "status" | "transactions" | "error" | "needs_check">): string {
  if (s.status === "parsing") return "Reading the statement. This can take a few minutes, and the report appears here when it is ready.";
  if (s.status === "failed") return s.error ?? "This statement could not be read.";
  const count = `${s.transactions} ${s.transactions === 1 ? "transaction" : "transactions"}`;
  return s.needs_check ? `${count}, please check them` : count;
}

/** Where a transaction's category came from, in words. */
export function categoryWords(t: Pick<StatementTxn, "category" | "category_source">): string {
  if (!t.category) return "Not sorted";
  const name = words(t.category);
  if (t.category_source === "user") return `${name}, set by you`;
  if (t.category_source === "unknown") return `${name}, a guess`;
  return name;
}
