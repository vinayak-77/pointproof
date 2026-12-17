import Link from "next/link";
import { connection } from "next/server";
import { Suspense } from "react";

import { CoreErrorNotice } from "@/components/CoreErrorNotice";
import { AdminFrame, Empty, Loading, SectionTitle, StatusText } from "@/components/ui";
import { core } from "@/lib/core";
import { formatDateTime, formatNumber } from "@/lib/format";
import type { CardSummary, DraftSummary } from "@/lib/types";

export default function AdminHome() {
  return (
    <AdminFrame current="cards">
      <Suspense fallback={<Loading what="the review queue" />}>
        <Queue />
      </Suspense>
    </AdminFrame>
  );
}

async function Queue() {
  await connection();
  let drafts: DraftSummary[];
  let cards: CardSummary[];
  try {
    [drafts, cards] = await Promise.all([
      core<DraftSummary[]>("/admin/review/drafts"),
      core<CardSummary[]>("/admin/cards"),
    ]);
  } catch (e) {
    return (
      <div className="pt-8">
        <CoreErrorNotice error={e} />
      </div>
    );
  }
  const openItems = drafts.reduce((sum, d) => sum + d.open_items, 0);

  return (
    <>
      <section className="py-10" aria-labelledby="hero">
        <p id="hero" className="text-sm text-ink-3">
          Rules waiting for a person
        </p>
        <p className="mt-1 text-3xl font-medium tracking-tight text-ink tabular-nums sm:text-4xl">
          {formatNumber(openItems)}
        </p>
        <p className="mt-1 text-sm text-ink-2">
          across {formatNumber(drafts.length)} {drafts.length === 1 ? "draft" : "drafts"}. Nothing reaches users until
          every rule is approved and the golden examples pass.
        </p>
      </section>

      <section aria-label="Drafts">
        <SectionTitle>Drafts</SectionTitle>
        {drafts.length === 0 ? (
          <Empty>No drafts. Refresh a card to read its terms again.</Empty>
        ) : (
          <ul>
            {drafts.map((d) => (
              <li key={d.id} className="border-b border-rule">
                <Link
                  href={`/admin/drafts/${d.id}`}
                  className="flex min-h-11 flex-wrap items-baseline justify-between gap-x-4 py-3 hover:bg-accent-soft"
                >
                  <span>
                    <span className="text-ink">{d.card_name}</span>
                    <span className="ml-2 text-sm text-ink-3">version {d.version}</span>
                  </span>
                  <span className="text-sm tabular-nums">
                    <StatusText status={d.status} />
                    <span className="ml-3 text-ink-2">
                      {formatNumber(d.open_items)} open
                    </span>
                    <span className="ml-3 text-ink-3">{formatDateTime(d.created_at)}</span>
                  </span>
                </Link>
              </li>
            ))}
          </ul>
        )}
      </section>

      <section className="mt-12" aria-label="Cards">
        <SectionTitle aside={<Link href="/admin/cards/new" className="text-accent underline underline-offset-4">Add a card</Link>}>
          Cards
        </SectionTitle>
        {cards.length === 0 ? (
          <Empty>No cards yet. Add one with the URLs of its terms pages.</Empty>
        ) : (
          <ul>
            {cards.map((c) => (
              <li key={c.card.id} className="border-b border-rule">
                <Link
                  href={`/admin/cards/${c.card.id}`}
                  className="flex min-h-11 flex-wrap items-baseline justify-between gap-x-4 py-3 hover:bg-accent-soft"
                >
                  <span>
                    <span className="text-xs tracking-widest text-ink-3 uppercase">{c.card.issuer}</span>
                    <span className="ml-3 text-ink">{c.card.name}</span>
                  </span>
                  <span className="text-sm tabular-nums">
                    <span className="text-ink-2">
                      {c.published_version === null ? "not published" : `published v${c.published_version}`}
                    </span>
                    {c.latest_refresh ? (
                      <span className="ml-3">
                        <StatusText status={c.latest_refresh.status} />
                      </span>
                    ) : null}
                  </span>
                </Link>
              </li>
            ))}
          </ul>
        )}
      </section>
    </>
  );
}
