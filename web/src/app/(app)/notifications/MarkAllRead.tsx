"use client";

import { useState, useTransition } from "react";

import { button } from "@/components/ui";

import { markAllRead } from "./actions";

export function MarkAllRead() {
  const [pending, start] = useTransition();
  const [error, setError] = useState<string | null>(null);
  return (
    <div className="text-right">
      <button
        type="button"
        className={button.secondary}
        disabled={pending}
        onClick={() =>
          start(async () => {
            const r = await markAllRead();
            setError(r.ok ? null : r.error);
          })
        }
      >
        {pending ? "Marking…" : "Mark all as read"}
      </button>
      {error ? <p className="mt-1 text-sm text-loss">{error}</p> : null}
    </div>
  );
}
