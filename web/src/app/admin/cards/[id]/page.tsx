import Link from "next/link";
import { notFound } from "next/navigation";
import { connection } from "next/server";
import { Suspense } from "react";

import { CoreErrorNotice } from "@/components/CoreErrorNotice";
import { AdminFrame, Empty, Loading, SectionTitle, StatusText } from "@/components/ui";
import { CoreError, core } from "@/lib/core";
import { formatDate, formatDateTime, formatNumber, formatRupeeAmount } from "@/lib/format";
import { words } from "@/lib/categories";
import type { CardDetail, GoldenExample } from "@/lib/types";

import { DeleteExampleButton, GoldenExampleForm, RefreshButton } from "./CardActions";

export default function CardPage({ params }: { params: Promise<{ id: string }> }) {
  return (
    <AdminFrame current="cards">
      <Suspense fallback={<Loading what="the card" />}>
        <CardView params={params} />
      </Suspense>
    </AdminFrame>
  );
}

async function CardView({ params }: { params: Promise<{ id: string }> }) {
  await connection();
  const { id } = await params;
  const cardId = Number(id);
  if (!Number.isInteger(cardId)) notFound();

  let detail: CardDetail;
  let examples: GoldenExample[];
  try {
    [detail, examples] = await Promise.all([
      core<CardDetail>(`/admin/cards/${cardId}`),
      core<GoldenExample[]>(`/admin/cards/${cardId}/golden-examples`),
    ]);
  } catch (e) {
    if (e instanceof CoreError && e.status === 404) notFound();
    return (
      <div className="pt-8">
        <CoreErrorNotice error={e} />
      </div>
    );
  }
  const { card } = detail;
  const busy = detail.refreshes[0]?.status === "fetching" || detail.refreshes[0]?.status === "extracting";

  return (
    <>
      <section className="flex flex-wrap items-end justify-between gap-6 py-10">
        <div>
          <p className="text-xs tracking-widest text-ink-3 uppercase">{card.issuer}</p>
          <h1 className="mt-1 font-serif text-2xl text-ink">{card.name}</h1>
          <p className="mt-2 text-sm text-ink-2">
            {detail.published_version === null
              ? "Not published yet."
              : `Version ${detail.published_version} is live.`}{" "}
            {detail.open_draft_id !== null ? (
              <Link href={`/admin/drafts/${detail.open_draft_id}`} className="text-accent underline underline-offset-4">
                Review the open draft
              </Link>
            ) : null}
          </p>
        </div>
        <RefreshButton cardId={card.id} busy={busy} />
      </section>

      <section aria-label="Terms pages">
        <SectionTitle>Terms pages</SectionTitle>
        <ul>
          {detail.sources.map((s) => (
            <li key={s.id} className="border-b border-rule py-3 font-mono text-sm break-all text-ink-2">
              {s.url}
            </li>
          ))}
        </ul>
      </section>

      <section className="mt-12" aria-label="Reads">
        <SectionTitle aside="latest 20">Reads of the terms</SectionTitle>
        {detail.refreshes.length === 0 ? (
          <Empty>Not read yet.</Empty>
        ) : (
          <ul>
            {detail.refreshes.map((r) => (
              <li key={r.id} className="flex flex-wrap justify-between gap-x-4 border-b border-rule py-3 text-sm">
                <span className="text-ink-2 tabular-nums">{formatDateTime(r.requested_at)}</span>
                <span>
                  <StatusText status={r.status} />
                  {r.requested_by ? <span className="ml-3 text-ink-3">by {r.requested_by}</span> : null}
                </span>
              </li>
            ))}
          </ul>
        )}
      </section>

      <section className="mt-12" aria-label="Golden examples">
        <SectionTitle aside={`${formatNumber(examples.length)} of at least 3`}>Golden examples</SectionTitle>
        <p className="mt-3 text-sm text-ink-2">
          Purchases with a known answer, worked out by hand from the bank&rsquo;s own example or terms. A draft
          publishes only when the engine matches every one.
        </p>
        {examples.length === 0 ? (
          <Empty>None yet.</Empty>
        ) : (
          <ul className="mt-4">
            {examples.map((g) => (
              <li key={g.id} className="flex flex-wrap items-start justify-between gap-4 border-b border-rule py-3">
                <div className="min-w-0">
                  <p className="text-ink">{g.name}</p>
                  <p className="mt-1 text-sm text-ink-2">
                    {words(g.purchase.category)}, {formatRupeeAmount(g.purchase.amount)},{" "}
                    {words(g.purchase.channel)}
                    {g.purchase.international ? ", international" : ""}, {formatDate(g.purchase.date)}
                  </p>
                  <p className="mt-1 text-sm text-ink-3">{g.source_note}</p>
                </div>
                <div className="flex items-center gap-4">
                  <span className="text-lg font-medium text-ink tabular-nums">
                    {formatNumber(g.expected_units)}
                    <span className="ml-1 text-sm font-normal text-ink-3">units</span>
                  </span>
                  <DeleteExampleButton id={g.id} name={g.name} />
                </div>
              </li>
            ))}
          </ul>
        )}
        <GoldenExampleForm cardId={card.id} />
      </section>
    </>
  );
}
