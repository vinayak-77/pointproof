import { connection } from "next/server";
import { Suspense } from "react";

import { CoreErrorNotice } from "@/components/CoreErrorNotice";
import { AdminFrame, Empty, Loading, SectionTitle } from "@/components/ui";
import { core } from "@/lib/core";
import { formatDateTime, formatNumber } from "@/lib/format";
import type { JobRow } from "@/lib/types";

import { RetryButton } from "./RetryButton";

export default function JobsPage() {
  return (
    <AdminFrame current="jobs">
      <Suspense fallback={<Loading what="failed jobs" />}>
        <Jobs />
      </Suspense>
    </AdminFrame>
  );
}

async function Jobs() {
  await connection();
  let jobs: JobRow[];
  try {
    jobs = await core<JobRow[]>("/admin/jobs?status=failed");
  } catch (e) {
    return (
      <div className="pt-8">
        <CoreErrorNotice error={e} />
      </div>
    );
  }
  return (
    <>
      <section className="py-10">
        <p className="text-sm text-ink-3">Failed jobs</p>
        <p className="mt-1 text-3xl font-medium tracking-tight text-ink tabular-nums">{formatNumber(jobs.length)}</p>
        <p className="mt-1 text-sm text-ink-2">Jobs that used all five attempts or hit a permanent error.</p>
      </section>
      <SectionTitle>Jobs</SectionTitle>
      {jobs.length === 0 ? (
        <Empty>Nothing has failed.</Empty>
      ) : (
        <ul>
          {jobs.map((j) => (
            <li key={j.id} className="flex flex-wrap items-start justify-between gap-4 border-b border-rule py-3">
              <div className="min-w-0">
                <p className="text-ink">
                  {j.type === "terms.fetch" ? "Fetch" : j.type === "terms.extract" ? "Extract" : j.type}
                  {j.card_name ? <span className="ml-2 text-ink-2">{j.card_name}</span> : null}
                </p>
                {j.url ? <p className="mt-1 font-mono text-xs break-all text-ink-3">{j.url}</p> : null}
                {j.error ? <p className="mt-1 text-sm text-loss">{j.error}</p> : null}
                <p className="mt-1 text-xs text-ink-3 tabular-nums">
                  {formatNumber(j.attempts)} {j.attempts === 1 ? "attempt" : "attempts"}
                  {j.updated_at ? `, last ${formatDateTime(j.updated_at)}` : ""}
                </p>
              </div>
              <RetryButton jobId={j.id} />
            </li>
          ))}
        </ul>
      )}
    </>
  );
}
