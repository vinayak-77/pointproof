import Link from "next/link";
import { notFound } from "next/navigation";
import { connection } from "next/server";
import { Suspense } from "react";

import { CoreErrorNotice } from "@/components/CoreErrorNotice";
import { Loading, Notice } from "@/components/ui";
import { words } from "@/lib/categories";
import { CoreError } from "@/lib/core";
import { formatDate, formatRupeesExact } from "@/lib/format";
import { userCore } from "@/lib/session";
import { categoryWords, periodWords, statusWords } from "@/lib/statements";
import type { StatementDetail, StatementReport } from "@/lib/types";

import { CategoryFix } from "./CategoryFix";
import { RefreshWhileReading } from "./RefreshWhileReading";

export const metadata = { title: "Statement · PointProof" };

const proof =
  "tabular-nums underline decoration-ink-3 decoration-dotted decoration-1 underline-offset-4 hover:decoration-ink";

export default function StatementPage({ params }: { params: Promise<{ id: string }> }) {
  return (
    <Suspense fallback={<Loading what="the statement" />}>
      <StatementView params={params} />
    </Suspense>
  );
}

/**
 * F7-S4/S5: what this card earned on the statement's purchases and what the best card in the wallet would have
 * earned. Every rupee is core-api's engine output, the gaps too; the page only lays them out.
 */
async function StatementView({ params }: { params: Promise<{ id: string }> }) {
  await connection();
  const { id } = await params;
  if (!/^\d{1,18}$/.test(id)) notFound();
  let detail: StatementDetail;
  let report: StatementReport;
  try {
    [detail, report] = await Promise.all([
      userCore<StatementDetail>(`/api/v1/me/statements/${id}`, {}, `/statements/${id}`),
      userCore<StatementReport>(`/api/v1/me/statements/${id}/report`, {}, `/statements/${id}`),
    ]);
  } catch (e) {
    if (e instanceof CoreError && e.status === 404) notFound();
    return (
      <div className="pt-8">
        <CoreErrorNotice error={e} />
      </div>
    );
  }
  const s = detail.statement;
  const lines = new Map(report.lines.map((l) => [l.txn_id, l]));
  const cardHref = `/cards/${s.card.slug}`;

  return (
    <>
      {s.status === "parsing" ? <RefreshWhileReading /> : null}
      <p className="pt-6">
        <Link href="/statements" className="inline-flex min-h-11 items-center text-sm text-ink-3 hover:text-ink">
          Back to statements
        </Link>
      </p>
      <section className="pb-10 pt-2" aria-labelledby="hero">
        <h1 id="hero" className="text-sm text-ink-3">
          {s.card.name} · {periodWords(s)}
        </h1>
        {report.gap !== null && report.earned !== null && report.best_possible !== null ? (
          <>
            <p className="mt-1 text-2xl font-medium tracking-tight text-ink tabular-nums sm:text-3xl">
              {formatRupeesExact(report.gap)}
            </p>
            <p className="mt-2 text-base text-ink">
              {report.gap > 0 ? "more with the best card for each purchase" : "nothing missed: this card was the best"}
            </p>
            <dl className="mt-4 grid max-w-md grid-cols-2 gap-x-6 gap-y-1 text-sm">
              <dt className="text-ink-3">This card earned</dt>
              <dd className="text-right">
                <Link href={cardHref} className={`text-ink ${proof}`}>
                  {formatRupeesExact(report.earned)}
                  <span className="sr-only">, see the bank&rsquo;s terms</span>
                </Link>
              </dd>
              <dt className="text-ink-3">Best possible</dt>
              <dd className="text-right text-ink tabular-nums">{formatRupeesExact(report.best_possible)}</dd>
              {report.spent !== null ? (
                <>
                  <dt className="text-ink-3">Spent</dt>
                  <dd className="text-right text-ink-2 tabular-nums">{formatRupeesExact(report.spent)}</dd>
                </>
              ) : null}
            </dl>
            {report.summary ? <p className="mt-4 max-w-prose text-sm text-ink-2">{report.summary}</p> : null}
          </>
        ) : (
          <p
            role="status"
            className={`mt-2 max-w-prose text-base ${s.status === "failed" ? "text-loss" : "text-ink-2"}`}
          >
            {s.status === "ready" ? (report.message ?? statusWords(s)) : statusWords(s)}
          </p>
        )}
      </section>

      {s.needs_check && s.status === "ready" ? (
        <div className="mb-8">
          <Notice tone="caution" title="Please check these transactions">
            This bank&rsquo;s layout is new to PointProof, so the rows were read by the model. Compare them with your
            statement and fix any category below.
          </Notice>
        </div>
      ) : null}

      {report.categories.length > 0 ? (
        <section aria-labelledby="categories-title">
          <h2 id="categories-title" className="border-b border-rule pb-2 font-serif text-lg text-ink">
            Where the difference is
          </h2>
          <ul>
            {report.categories.map((c) => (
              <li key={c.category} className="border-b border-rule py-3">
                <div className="flex items-baseline justify-between gap-4">
                  <p className="min-w-0 text-base text-ink">{words(c.category)}</p>
                  <p className={`shrink-0 text-base tabular-nums ${c.gap > 0 ? "text-ink" : "text-ink-3"}`}>
                    {c.gap > 0 ? `${formatRupeesExact(c.gap)} more` : "No difference"}
                  </p>
                </div>
                <div className="mt-1 flex flex-wrap justify-between gap-x-4 text-sm text-ink-3 tabular-nums">
                  <span>
                    {formatRupeesExact(c.spent)} spent · earned {formatRupeesExact(c.earned)}
                  </span>
                  <span>
                    {c.best_card} earns {formatRupeesExact(c.best)}
                  </span>
                </div>
              </li>
            ))}
          </ul>
        </section>
      ) : null}

      {report.cards.length > 1 ? (
        <section className="mt-12" aria-labelledby="cards-title">
          <h2 id="cards-title" className="border-b border-rule pb-2 font-serif text-lg text-ink">
            The same purchases on each of your cards
          </h2>
          <ul>
            {report.cards.map((c) => (
              <li key={c.wallet_card_id} className="flex items-baseline justify-between gap-4 border-b border-rule py-3">
                <span className="text-base text-ink">{c.name}</span>
                <span className="text-base text-ink tabular-nums">{formatRupeesExact(c.total)}</span>
              </li>
            ))}
          </ul>
        </section>
      ) : null}

      {detail.transactions.length > 0 ? (
        <section className="mt-12" aria-labelledby="txns-title">
          <h2 id="txns-title" className="border-b border-rule pb-2 font-serif text-lg text-ink">
            Transactions
          </h2>
          <ul>
            {detail.transactions.map((t) => {
              const line = lines.get(t.id);
              return (
                <li key={t.id} className="border-b border-rule py-3">
                  <div className="flex items-baseline justify-between gap-4">
                    <p className="min-w-0 break-words text-base text-ink">{t.description}</p>
                    <p className={`shrink-0 text-base tabular-nums ${t.kind === "credit" ? "text-accent" : "text-ink"}`}>
                      {t.kind === "credit" ? `${formatRupeesExact(t.amount)} paid in` : formatRupeesExact(t.amount)}
                    </p>
                  </div>
                  <div className="mt-1 flex flex-wrap items-center justify-between gap-x-4 gap-y-2 text-sm text-ink-3">
                    <span className="tabular-nums">
                      {formatDate(t.date)}
                      {t.international ? " · International" : ""}
                      {line ? ` · earned ${formatRupeesExact(line.earned)}` : ""}
                      {line && line.best > line.earned ? `, ${line.best_card} ${formatRupeesExact(line.best)}` : ""}
                    </span>
                    {t.kind === "debit" ? (
                      <span className="flex items-center gap-2">
                        {t.category_source === "user" || t.category_source === "unknown" || !t.category ? (
                          <span>{categoryWords(t)}</span>
                        ) : null}
                        <CategoryFix statementId={s.id} txnId={t.id} category={t.category} description={t.description} />
                      </span>
                    ) : null}
                  </div>
                </li>
              );
            })}
          </ul>
        </section>
      ) : null}

      {report.notes.length > 0 && report.gap !== null ? (
        <ul className="mt-8 max-w-prose list-disc pl-5 text-sm text-ink-3">
          {report.notes.map((n) => (
            <li key={n}>{n}</li>
          ))}
        </ul>
      ) : null}
      {s.file_deleted ? <p className="mt-4 text-sm text-ink-3">The PDF has been deleted.</p> : null}
    </>
  );
}
