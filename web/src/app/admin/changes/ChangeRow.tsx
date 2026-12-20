"use client";

import Link from "next/link";
import { useState, useTransition } from "react";

import { button } from "@/components/ui";
import { changeTypeWords, readableTerms } from "@/lib/changes";
import { formatDateTime } from "@/lib/format";
import type { TermChange } from "@/lib/types";

import { closeTermChange } from "../actions";

export function ChangeRow({ change }: { change: TermChange }) {
  const [pending, start] = useTransition();
  const [closed, setClosed] = useState(false);
  const [error, setError] = useState<string | null>(null);

  function close() {
    setError(null);
    start(async () => {
      const result = await closeTermChange(change.id);
      if (result.ok) setClosed(true);
      else setError(result.error);
    });
  }

  const unlabelled = change.change_type === "unclassified";
  return (
    <li className="border-b border-rule py-5">
      <div className="flex flex-wrap items-baseline justify-between gap-x-4">
        <p className="text-base text-ink">
          <Link href={`/admin/cards/${change.card_id}`} className="underline-offset-4 hover:underline">
            {change.card_name}
          </Link>
          {change.section ? <span className="text-ink-3">, {change.section}</span> : null}
        </p>
        <p className="text-sm text-ink-3">{formatDateTime(change.created_at)}</p>
      </div>
      <p className={`mt-1 text-sm ${unlabelled ? "text-caution" : "text-ink-2"}`}>
        {changeTypeWords(change.change_type)}
        {change.summary ? <span className="text-ink-2">. {change.summary}</span> : null}
        {unlabelled ? <span className="text-ink-2">. Read both versions and label it yourself.</span> : null}
      </p>
      <dl className="mt-3 grid gap-3 sm:grid-cols-2 sm:gap-6">
        <div>
          <dt className="text-xs text-ink-3">Before</dt>
          <dd className="mt-1 font-serif text-sm whitespace-pre-wrap text-ink-2 italic">
            {change.old_text ? readableTerms(change.old_text) : <span className="font-sans not-italic text-ink-3">Not on the old page</span>}
          </dd>
        </div>
        <div>
          <dt className="text-xs text-ink-3">After</dt>
          <dd className="mt-1 font-serif text-sm whitespace-pre-wrap text-ink italic">
            {change.new_text ? readableTerms(change.new_text) : <span className="font-sans not-italic text-ink-3">Removed from the page</span>}
          </dd>
        </div>
      </dl>
      <div className="mt-3 flex flex-wrap items-center gap-2">
        {closed ? (
          <p role="status" className="text-sm text-ink-2">
            Closed. It will not appear in the card&rsquo;s history.
          </p>
        ) : (
          <button type="button" className={button.quiet} disabled={pending} onClick={close}>
            Close, no difference to cardholders
          </button>
        )}
        {error ? (
          <p role="alert" className="text-sm text-loss">
            {error}
          </p>
        ) : null}
      </div>
    </li>
  );
}
