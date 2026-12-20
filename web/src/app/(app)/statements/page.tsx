import Link from "next/link";
import { connection } from "next/server";
import { Suspense } from "react";

import { CoreErrorNotice } from "@/components/CoreErrorNotice";
import { Loading, button } from "@/components/ui";
import { userCore } from "@/lib/session";
import { periodWords, statusWords } from "@/lib/statements";
import type { StatementSummary, WalletCard } from "@/lib/types";

import { UploadForm } from "./UploadForm";

export const metadata = { title: "Statements · PointProof" };

export default function StatementsPage() {
  return (
    <Suspense fallback={<Loading what="your statements" />}>
      <Statements />
    </Suspense>
  );
}

/** F7: upload a statement, then see each one's state. The report is on the statement's own page. */
async function Statements() {
  await connection();
  let cards: WalletCard[];
  let statements: StatementSummary[];
  try {
    [cards, statements] = await Promise.all([
      userCore<WalletCard[]>("/api/v1/me/wallet", {}, "/statements"),
      userCore<StatementSummary[]>("/api/v1/me/statements", {}, "/statements"),
    ]);
  } catch (e) {
    return (
      <div className="pt-8">
        <CoreErrorNotice error={e} />
      </div>
    );
  }

  return (
    <>
      <section className="pb-10 pt-10" aria-labelledby="upload-title">
        <h1 id="upload-title" className="font-serif text-xl text-ink">
          What did your card really earn?
        </h1>
        <p className="mt-2 max-w-prose text-sm text-ink-2">
          Upload a credit card statement. PointProof reads each purchase, works out what this card earned and what your
          best card would have earned. Names, card numbers, phone numbers and addresses are removed before anything is
          read, and the PDF is deleted once it is read.
        </p>
        {cards.length === 0 ? (
          <>
            <p className="mt-4 text-sm text-ink-2">Add the card first, so PointProof knows its rules.</p>
            <Link href="/wallet/add" className={`${button.primary} mt-4`}>
              Add a card
            </Link>
          </>
        ) : (
          <UploadForm cards={cards.map((c) => ({ id: c.id, name: c.nickname ?? c.card.name }))} />
        )}
      </section>

      <section aria-labelledby="list-title">
        <h2 id="list-title" className="border-b border-rule pb-2 font-serif text-lg text-ink">
          Your statements
        </h2>
        {statements.length === 0 ? (
          <p className="py-4 text-sm text-ink-3">No statements yet.</p>
        ) : (
          <ul>
            {statements.map((s) => (
              <li key={s.id} className="border-b border-rule">
                <Link href={`/statements/${s.id}`} className="block min-h-11 py-3 hover:bg-surface">
                  <span className="flex flex-wrap items-baseline justify-between gap-x-4">
                    <span className="text-base text-ink">{s.card.name}</span>
                    <span className="text-sm text-ink-3 tabular-nums">{periodWords(s)}</span>
                  </span>
                  <span className={`mt-1 block text-sm ${s.status === "failed" ? "text-loss" : "text-ink-2"}`}>
                    {statusWords(s)}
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
