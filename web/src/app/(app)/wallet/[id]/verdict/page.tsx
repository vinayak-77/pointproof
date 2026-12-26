import Link from "next/link";
import { notFound } from "next/navigation";
import { connection } from "next/server";
import { Suspense } from "react";

import { CoreErrorNotice } from "@/components/CoreErrorNotice";
import { Loading, button } from "@/components/ui";
import { choiceTitle, choices, feeLine, shareWords } from "@/lib/advisor";
import { CoreError } from "@/lib/core";
import { formatDate, formatRupeesExact } from "@/lib/format";
import { userCore } from "@/lib/session";
import type { Verdict } from "@/lib/types";

export const metadata = { title: "Keep, downgrade or cancel · PointProof" };

const proof =
  "tabular-nums underline decoration-ink-3 decoration-dotted decoration-1 underline-offset-4 hover:decoration-ink";

export default function VerdictPage({ params }: { params: Promise<{ id: string }> }) {
  return (
    <Suspense fallback={<Loading what="the verdict" />}>
      <VerdictView params={params} />
    </Suspense>
  );
}

/**
 * F12-S3: keep, downgrade or cancel one wallet card, from its share of the user's spending. The three choices,
 * their net values and the reason all come from core-api; the page shows them in a fixed order.
 */
async function VerdictView({ params }: { params: Promise<{ id: string }> }) {
  await connection();
  const { id } = await params;
  if (!/^\d{1,18}$/.test(id)) notFound();
  let v: Verdict;
  try {
    v = await userCore<Verdict>(`/api/v1/me/wallet/${id}/verdict`, {}, `/wallet/${id}/verdict`);
  } catch (e) {
    if (e instanceof CoreError && e.status === 404) notFound();
    return (
      <div className="pt-8">
        <CoreErrorNotice error={e} />
      </div>
    );
  }
  const list = choices(v);
  const winner = list.find((c) => c.kind === v.verdict) ?? null;
  const share = shareWords(v.share);

  return (
    <>
      <p className="pt-6">
        <Link href="/wallet" className="inline-flex min-h-11 items-center text-sm text-ink-3 hover:text-ink">
          Back to wallet
        </Link>
      </p>
      <section className="pb-10 pt-2" aria-labelledby="hero">
        <h1 id="hero" className="text-sm text-ink-3">
          {v.card.name}: keep, downgrade or cancel
        </h1>
        {winner ? (
          <>
            <p className="mt-1 text-2xl font-medium tracking-tight text-ink sm:text-3xl">
              <Link href={`/cards/${winner.card?.slug ?? v.card.slug}`} className={proof}>
                {formatRupeesExact(winner.net)}
                <span className="sr-only">, see the bank&rsquo;s terms</span>
              </Link>
            </p>
            <p className="mt-2 text-base text-ink">{choiceTitle(winner)}, a year</p>
            <p className="mt-2 max-w-prose text-sm text-ink-2">{v.reason}</p>
          </>
        ) : (
          <>
            <p className="mt-2 max-w-prose text-base text-ink-2">{v.message}</p>
            <Link href="/advisor" className={`${button.secondary} mt-4`}>
              Fill in the questionnaire
            </Link>
          </>
        )}
        {v.anniversary ? (
          <p className="mt-4 text-sm text-ink-3">Your card anniversary is on {formatDate(v.anniversary)}.</p>
        ) : (
          <p className="mt-4 text-sm text-ink-3">Set the card anniversary on the wallet page to be reminded before the fee.</p>
        )}
      </section>

      {list.length > 0 ? (
        <section aria-labelledby="choices-title">
          <h2 id="choices-title" className="border-b border-rule pb-2 font-serif text-lg text-ink">
            The three choices, a year
          </h2>
          <ul>
            {list.map((c) => (
              <li
                key={c.kind}
                className={`border-b border-rule py-3 ${c.kind === v.verdict ? "-mx-3 bg-accent-soft px-3" : ""}`}
              >
                <div className="flex items-baseline justify-between gap-4">
                  <p className="min-w-0 text-base text-ink">
                    {choiceTitle(c)}
                    {c.kind === v.verdict ? <span className="text-sm text-ink-3"> · Best</span> : null}
                  </p>
                  <Link href={`/cards/${c.card?.slug ?? v.card.slug}`} className={`shrink-0 text-base ${c.net < 0 ? "text-loss" : "text-ink"} ${proof}`}>
                    {c.net < 0 ? `costs you ${formatRupeesExact(-c.net)}` : formatRupeesExact(c.net)}
                    <span className="sr-only">, see the bank&rsquo;s terms</span>
                  </Link>
                </div>
                <div className="mt-1 flex flex-wrap justify-between gap-x-4 text-sm text-ink-3 tabular-nums">
                  <span className="max-w-prose">{c.detail}</span>
                  <span className="sm:text-right">{c.kind === "cancel" ? `${formatRupeesExact(c.rewards)} on your other cards` : feeLine(c)}</span>
                </div>
              </li>
            ))}
          </ul>
          <p className="mt-3 text-sm text-ink-3">
            {share.length
              ? `Based on the spending this card earns most on: ${share.join(", ").toLowerCase()}.`
              : "None of your spending earns most on this card."}
          </p>
        </section>
      ) : null}

      {v.sources.length > 0 ? (
        <section className="mt-12" aria-labelledby="sources-title">
          <h2 id="sources-title" className="border-b border-rule pb-2 font-serif text-lg text-ink">
            From {v.card.issuer}&rsquo;s terms
          </h2>
          <ul>
            {v.sources.map((s) => (
              <li key={s.rule_key} className="border-b border-rule py-3">
                <blockquote className="font-serif text-base italic text-ink">&ldquo;{s.quote}&rdquo;</blockquote>
                <p className="mt-1 text-sm text-ink-3">As read on {formatDate(s.fetched_at)}</p>
              </li>
            ))}
          </ul>
        </section>
      ) : null}

      <p className="mt-8 max-w-prose text-sm text-ink-3">
        {v.disclaimer} Joining fees and welcome offers are not counted.
      </p>
    </>
  );
}
