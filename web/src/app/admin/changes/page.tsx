import { connection } from "next/server";
import { Suspense } from "react";

import { CoreErrorNotice } from "@/components/CoreErrorNotice";
import { AdminFrame, Empty, Loading, SectionTitle } from "@/components/ui";
import { core } from "@/lib/core";
import { formatNumber } from "@/lib/format";
import type { TermChange } from "@/lib/types";

import { ChangeRow } from "./ChangeRow";

export default function ChangesPage() {
  return (
    <AdminFrame current="changes">
      <Suspense fallback={<Loading what="changes" />}>
        <Changes />
      </Suspense>
    </AdminFrame>
  );
}

async function Changes() {
  await connection();
  let changes: TermChange[];
  try {
    changes = await core<TermChange[]>("/admin/term-changes?status=open");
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
          Changes found on bank pages
        </p>
        <p className="mt-1 text-3xl font-medium tracking-tight text-ink tabular-nums">{formatNumber(changes.length)}</p>
        <p className="mt-1 max-w-prose text-sm text-ink-2">
          Open changes join the card&rsquo;s public history when its next version is published, and holders who lose
          money are told. Close a change that makes no difference to cardholders.
        </p>
      </section>
      <section aria-label="Open changes">
        <SectionTitle>Open changes</SectionTitle>
        {changes.length === 0 ? (
          <Empty>No open changes. The radar checks every published card each night.</Empty>
        ) : (
          <ul>
            {changes.map((c) => (
              <ChangeRow key={c.id} change={c} />
            ))}
          </ul>
        )}
      </section>
    </>
  );
}
