import { connection } from "next/server";
import { Suspense } from "react";

import { CoreErrorNotice } from "@/components/CoreErrorNotice";
import { AdminFrame, Empty, Loading, SectionTitle } from "@/components/ui";
import { core } from "@/lib/core";
import { formatNumber } from "@/lib/format";
import type { UserReport } from "@/lib/types";

import { ReportRow } from "./ReportRow";

export default function ReportsPage() {
  return (
    <AdminFrame current="reports">
      <Suspense fallback={<Loading what="reports" />}>
        <Reports />
      </Suspense>
    </AdminFrame>
  );
}

async function Reports() {
  await connection();
  let reports: UserReport[];
  try {
    reports = await core<UserReport[]>("/admin/reports?status=open");
  } catch (e) {
    return (
      <div className="pt-8">
        <CoreErrorNotice error={e} />
      </div>
    );
  }
  return (
    <>
      <section className="py-10" aria-labelledby="hero">
        <p id="hero" className="text-sm text-ink-3">
          Problems reported by readers
        </p>
        <p className="mt-1 text-3xl font-medium tracking-tight text-ink tabular-nums">{formatNumber(reports.length)}</p>
        <p className="mt-1 text-sm text-ink-2">
          Accepting a report does not change the rules. Fix them by refreshing the card and reviewing the new draft.
        </p>
      </section>
      <section aria-label="Open reports">
        <SectionTitle>Open reports</SectionTitle>
        {reports.length === 0 ? (
          <Empty>No open reports.</Empty>
        ) : (
          <ul>
            {reports.map((r) => (
              <ReportRow key={r.id} report={r} />
            ))}
          </ul>
        )}
      </section>
    </>
  );
}
