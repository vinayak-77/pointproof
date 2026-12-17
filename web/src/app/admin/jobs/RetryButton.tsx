"use client";

import { useRouter } from "next/navigation";
import { useState, useTransition } from "react";

import { retryJob } from "@/app/admin/actions";
import { button } from "@/components/ui";

export function RetryButton({ jobId }: { jobId: number }) {
  const router = useRouter();
  const [pending, start] = useTransition();
  const [error, setError] = useState<string | null>(null);
  return (
    <div className="flex flex-col items-end gap-1">
      <button
        type="button"
        className={button.secondary}
        disabled={pending}
        onClick={() =>
          start(async () => {
            const r = await retryJob(jobId);
            setError(r.ok ? null : r.error);
            router.refresh();
          })
        }
      >
        {pending ? "Queuing…" : "Retry"}
      </button>
      {error ? (
        <p role="alert" className="text-sm text-loss">
          {error}
        </p>
      ) : null}
    </div>
  );
}
