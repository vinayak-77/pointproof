"use client";

import { useRef, useState } from "react";

import { button, label as labelClass } from "@/components/ui";
import { formatDate } from "@/lib/format";
import { hostOf } from "@/lib/proof";
import type { RuleRow } from "@/lib/rules";
import type { PublicSource } from "@/lib/types";

import { reportProblem } from "../actions";

// The card's rules as ledger rows. Each summary is a proof mark: it opens the proof sheet with the bank's sentence.
export function RuleLedger({
  slug,
  version,
  rows,
  sources,
}: {
  slug: string;
  version: number;
  rows: RuleRow[];
  sources: Record<string, PublicSource[]>;
}) {
  const dialog = useRef<HTMLDialogElement>(null);
  const [open, setOpen] = useState<RuleRow | null>(null);

  function show(row: RuleRow) {
    setOpen(row);
    dialog.current?.showModal();
  }

  return (
    <section aria-labelledby="rules">
      <h2 id="rules" className="border-b border-rule pb-2 font-serif text-lg text-ink">
        Rules
      </h2>
      <ul>
        {rows.map((row) => (
          <li key={row.key} className="grid gap-1 border-b border-rule py-3 sm:grid-cols-[10rem_1fr] sm:items-center sm:gap-4">
            <span className="text-sm text-ink-3">{row.block}</span>
            <button
              type="button"
              onClick={() => show(row)}
              className="min-h-11 text-left text-base text-ink underline decoration-ink-3 decoration-dotted decoration-1 underline-offset-4 hover:decoration-ink"
              aria-haspopup="dialog"
            >
              {row.summary}
              <span className="sr-only">, show the bank&rsquo;s wording</span>
            </button>
          </li>
        ))}
      </ul>

      <dialog
        ref={dialog}
        onClose={() => setOpen(null)}
        aria-labelledby="proof-title"
        className="m-0 mt-auto w-full max-w-none rounded-t-sheet bg-surface p-0 text-ink shadow-float backdrop:bg-scrim sm:m-auto sm:max-w-lg sm:rounded-sheet"
      >
        {open ? (
          <ProofSheet
            key={open.key}
            slug={slug}
            version={version}
            row={open}
            quotes={sources[open.key] ?? []}
            onClose={() => dialog.current?.close()}
          />
        ) : null}
      </dialog>
    </section>
  );
}

function ProofSheet({
  slug,
  version,
  row,
  quotes,
  onClose,
}: {
  slug: string;
  version: number;
  row: RuleRow;
  quotes: PublicSource[];
  onClose: () => void;
}) {
  const [reporting, setReporting] = useState(false);
  const [note, setNote] = useState("");
  const [state, setState] = useState<{ kind: "idle" | "sending" | "sent" } | { kind: "error"; message: string }>({
    kind: "idle",
  });

  async function send(e: React.FormEvent) {
    e.preventDefault();
    setState({ kind: "sending" });
    const result = await reportProblem(slug, row.key, note);
    setState(result.ok ? { kind: "sent" } : { kind: "error", message: result.error });
  }

  return (
    <div className="p-6">
      <div className="flex items-start justify-between gap-4">
        <div>
          <p className="text-sm text-ink-3">{row.block}</p>
          <h3 id="proof-title" className="mt-1 text-base font-medium text-ink">
            {row.summary}
          </h3>
        </div>
        <button type="button" onClick={onClose} className={button.quiet} autoFocus>
          Close
        </button>
      </div>

      <div className="mt-4 border-t border-rule pt-4">
        {quotes.length === 0 ? (
          <p className="text-sm text-ink-2">No sentence is stored for this rule.</p>
        ) : (
          quotes.map((q, i) => (
            <figure key={i} className={i > 0 ? "mt-4" : undefined}>
              <blockquote className="font-serif text-lg text-ink italic">&ldquo;{q.quote}&rdquo;</blockquote>
              <figcaption className="mt-2 text-sm text-ink-3">
                <a href={q.url} target="_blank" rel="noopener noreferrer" className="text-ink-2 underline underline-offset-4 hover:text-ink">
                  {hostOf(q.url)}
                </a>
                , as read on {formatDate(q.fetched_at)}. Rules version {version}.
              </figcaption>
            </figure>
          ))
        )}
      </div>

      <div className="mt-6 border-t border-rule pt-4">
        {state.kind === "sent" ? (
          <p role="status" className="text-sm text-ink-2">
            Thanks. A person will check this rule against the bank&rsquo;s document.
          </p>
        ) : !reporting ? (
          <button type="button" onClick={() => setReporting(true)} className={button.quiet}>
            Report a problem
          </button>
        ) : (
          <form onSubmit={send} className="space-y-3">
            <label htmlFor="report-note" className={labelClass}>
              What looks wrong with this rule?
            </label>
            <textarea
              id="report-note"
              value={note}
              onChange={(e) => setNote(e.target.value)}
              maxLength={500}
              rows={3}
              required
              className="block w-full rounded-control border border-rule bg-surface px-3 py-2 text-base text-ink focus:border-accent"
            />
            <div className="flex items-center justify-between gap-4">
              <span className="text-xs text-ink-3">{note.length} of 500</span>
              <button type="submit" disabled={state.kind === "sending" || note.trim() === ""} className={button.secondary}>
                {state.kind === "sending" ? "Sending…" : "Send report"}
              </button>
            </div>
            {state.kind === "error" ? (
              <p role="alert" className="text-sm text-loss">
                {state.message}
              </p>
            ) : null}
          </form>
        )}
      </div>
    </div>
  );
}
