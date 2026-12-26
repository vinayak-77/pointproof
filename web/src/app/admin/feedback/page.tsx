import { connection } from "next/server";
import { Suspense } from "react";

import { CoreErrorNotice } from "@/components/CoreErrorNotice";
import { AdminFrame, Empty, Loading, SectionTitle } from "@/components/ui";
import { core } from "@/lib/core";
import { formatNumber } from "@/lib/format";
import type { FeedbackItem } from "@/lib/types";

import { FeedbackRow } from "./FeedbackRow";

export default function FeedbackPage() {
  return (
    <AdminFrame current="feedback">
      <Suspense fallback={<Loading what="feedback" />}>
        <List />
      </Suspense>
    </AdminFrame>
  );
}

async function List() {
  await connection();
  let items: FeedbackItem[];
  try {
    items = await core<FeedbackItem[]>("/admin/feedback?status=open");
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
          Feedback to read
        </p>
        <p className="mt-1 text-3xl font-medium tracking-tight text-ink tabular-nums">{formatNumber(items.length)}</p>
        <p className="mt-1 max-w-prose text-sm text-ink-2">Sent from the &ldquo;Send feedback&rdquo; link on every page.</p>
      </section>
      <section aria-label="Open feedback">
        <SectionTitle>Open feedback</SectionTitle>
        {items.length === 0 ? (
          <Empty>Nothing new.</Empty>
        ) : (
          <ul>
            {items.map((f) => (
              <FeedbackRow key={f.id} item={f} />
            ))}
          </ul>
        )}
      </section>
    </>
  );
}
