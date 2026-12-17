"use client";

import Link from "next/link";
import { useState, useTransition } from "react";

import { button } from "@/components/ui";
import { formatDateTime } from "@/lib/format";
import type { UserReport } from "@/lib/types";

import { resolveReport } from "../actions";

export function ReportRow({ report }: { report: UserReport }) {
  const [pending, start] = useTransition();
  const [done, setDone] = useState<"accepted" | "dismissed" | null>(null);
  const [error, setError] = useState<string | null>(null);

  function decide(accepted: boolean) {
    setError(null);
    start(async () => {
      const result = await resolveReport(report.id, accepted, "");
      if (result.ok) setDone(accepted ? "accepted" : "dismissed");
      else setError(result.error);
    });
  }

  return (
    <li className="border-b border-rule py-4">
      <div className="flex flex-wrap items-baseline justify-between gap-x-4">
        <p className="text-base text-ink">
          <Link href={`/cards/${report.card_slug}`} className="underline-offset-4 hover:underline">
            {report.card_name}
          </Link>
          <span className="text-ink-3">, version {report.version}, rule </span>
          <code className="font-mono text-sm text-ink-2">{report.rule_key}</code>
        </p>
        <p className="text-sm text-ink-3">{formatDateTime(report.created_at)}</p>
      </div>
      <p className="mt-2 max-w-prose text-sm whitespace-pre-wrap text-ink-2">{report.note}</p>
      {report.rule_set_status !== "published" ? (
        <p className="mt-1 text-sm text-ink-3">This version has since been replaced.</p>
      ) : null}
      <div className="mt-3 flex flex-wrap items-center gap-2">
        {done ? (
          <p role="status" className="text-sm text-ink-2">
            Report {done}.
          </p>
        ) : (
          <>
            <button type="button" className={button.secondary} disabled={pending} onClick={() => decide(true)}>
              Accept
            </button>
            <button type="button" className={button.quiet} disabled={pending} onClick={() => decide(false)}>
              Dismiss
            </button>
          </>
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
