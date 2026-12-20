"use client";

import { useState, useTransition } from "react";

import { button } from "@/components/ui";
import { formatDateTime } from "@/lib/format";
import type { FeedbackItem } from "@/lib/types";

import { closeFeedback } from "../actions";

export function FeedbackRow({ item }: { item: FeedbackItem }) {
  const [pending, start] = useTransition();
  const [done, setDone] = useState(false);
  const [error, setError] = useState<string | null>(null);
  return (
    <li className="border-b border-rule py-4">
      <div className="flex flex-wrap items-baseline justify-between gap-x-4">
        <p className="text-sm text-ink-2">
          {item.user_email ?? "A visitor"} <span className="text-ink-3">on</span>{" "}
          <code className="font-mono text-sm text-ink-2">{item.page}</code>
        </p>
        <p className="text-sm text-ink-3">{formatDateTime(item.created_at)}</p>
      </div>
      <p className="mt-2 max-w-prose text-base whitespace-pre-wrap text-ink">{item.message}</p>
      <div className="mt-3 flex flex-wrap items-center gap-2">
        {done ? (
          <p role="status" className="text-sm text-ink-2">
            Marked as read.
          </p>
        ) : (
          <button
            type="button"
            className={button.quiet}
            disabled={pending}
            onClick={() =>
              start(async () => {
                const r = await closeFeedback(item.id);
                if (r.ok) setDone(true);
                else setError(r.error);
              })
            }
          >
            Mark as read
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
