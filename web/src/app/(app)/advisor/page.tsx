import Link from "next/link";
import { connection } from "next/server";
import { Suspense } from "react";

import { CoreErrorNotice } from "@/components/CoreErrorNotice";
import { Loading } from "@/components/ui";
import { feeLine, gainLine, sourceWords } from "@/lib/advisor";
import { words } from "@/lib/categories";
import { formatRupeeAmount, formatRupeesExact } from "@/lib/format";
import { userCore } from "@/lib/session";
import type { Advice } from "@/lib/types";

import { ProfileForm } from "./ProfileForm";

export const metadata = { title: "Compare cards · PointProof" };

const proof =
  "tabular-nums underline decoration-ink-3 decoration-dotted decoration-1 underline-offset-4 hover:decoration-ink";

export default function AdvisorPage() {
  return (
    <Suspense fallback={<Loading what="the comparison" />}>
      <AdvisorView />
    </Suspense>
  );
}

/**
 * F12-S2: every card with verified rules, ranked by what it is worth a year on the user's spending after fees.
 * All figures come from core-api's engine replay; this page lays them out and does no arithmetic.
 */
async function AdvisorView() {
  await connection();
  let advice: Advice;
  try {
    advice = await userCore<Advice>("/api/v1/me/advisor", {}, "/advisor");
  } catch (e) {
    return (
      <div className="pt-8">
        <CoreErrorNotice error={e} />
      </div>
    );
  }
  const { profile, cards } = advice;
  const top = cards[0];

  return (
    <>
      <section className="py-10" aria-labelledby="hero">
        <h1 id="hero" className="text-sm text-ink-3">
          Best card for your spending, a year after fees
        </h1>
        {top ? (
          <>
            <p className="mt-1 text-2xl font-medium tracking-tight text-ink sm:text-3xl">
              <Link href={`/cards/${top.card.slug}`} className={proof}>
                {formatRupeesExact(top.net)}
                <span className="sr-only">, see the bank&rsquo;s terms for {top.card.name}</span>
              </Link>
            </p>
            <p className="mt-2 text-base text-ink">{top.card.name}</p>
            {advice.summary ? <p className="mt-2 max-w-prose text-sm text-ink-2">{advice.summary}</p> : null}
          </>
        ) : (
          <p className="mt-2 max-w-prose text-base text-ink-2">{advice.message ?? advice.summary}</p>
        )}
      </section>

      <section aria-labelledby="profile-title">
        <h2 id="profile-title" className="border-b border-rule pb-2 font-serif text-lg text-ink">
          Your spending
        </h2>
        {profile.lines.length === 0 ? (
          <p className="py-3 text-sm text-ink-2">
            Record your spends on the wallet page, or answer six questions about a usual month.
          </p>
        ) : (
          <>
            <ul>
              {profile.lines.map((l) => (
                <li key={l.category} className="flex items-baseline justify-between gap-4 border-b border-rule py-3">
                  <span className="text-base text-ink">{words(l.category)}</span>
                  <span className="text-right">
                    <span className="block text-base text-ink tabular-nums">{formatRupeeAmount(l.yearly)} a year</span>
                    <span className="block text-sm text-ink-3 tabular-nums">{formatRupeeAmount(l.monthly)} a month</span>
                  </span>
                </li>
              ))}
              <li className="flex items-baseline justify-between gap-4 py-3">
                <span className="text-sm text-ink-2">Total</span>
                <span className="text-base font-medium text-ink tabular-nums">{formatRupeeAmount(profile.yearly_total)} a year</span>
              </li>
            </ul>
            <p className="text-sm text-ink-3">{sourceWords(profile)}</p>
          </>
        )}
        <ProfileForm profile={profile} />
      </section>

      {cards.length > 0 ? (
        <section className="mt-12" aria-labelledby="cards-title">
          <h2 id="cards-title" className="border-b border-rule pb-2 font-serif text-lg text-ink">
            Every verified card, on this spending
          </h2>
          <ol>
            {cards.map((o) => {
              const gain = gainLine(o, advice.best_held);
              return (
                <li
                  key={o.card.slug}
                  className={`border-b border-rule py-3 ${o.rank === 1 ? "-mx-3 bg-accent-soft px-3" : ""}`}
                >
                  <div className="flex items-baseline justify-between gap-4">
                    <div className="flex min-w-0 gap-3">
                      <span className="w-5 shrink-0 text-sm text-ink-3 tabular-nums">{o.rank}</span>
                      <p className="text-base text-ink">{o.card.name}</p>
                    </div>
                    <Link href={`/cards/${o.card.slug}`} className={`shrink-0 text-base ${o.net < 0 ? "text-loss" : "text-ink"} ${proof}`}>
                      {o.net < 0 ? `costs you ${formatRupeesExact(-o.net)}` : formatRupeesExact(o.net)}
                      <span className="sr-only">, see the bank&rsquo;s terms for {o.card.name}</span>
                    </Link>
                  </div>
                  <div className="mt-1 flex flex-wrap justify-between gap-x-4 pl-8 text-sm text-ink-3 tabular-nums">
                    <span>
                      {o.card.issuer}
                      {o.held ? " · In your wallet" : ""}
                    </span>
                    <span className="sm:text-right">
                      {feeLine(o)}
                      {gain ? <span className="block">{gain}</span> : null}
                    </span>
                  </div>
                </li>
              );
            })}
          </ol>
          <ul className="mt-4 space-y-1 text-sm text-ink-3">
            {advice.notes.map((n) => (
              <li key={n}>{n}</li>
            ))}
          </ul>
        </section>
      ) : null}
    </>
  );
}
