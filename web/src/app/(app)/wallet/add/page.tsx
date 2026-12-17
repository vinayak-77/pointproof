import { connection } from "next/server";
import { Suspense } from "react";

import { CoreErrorNotice } from "@/components/CoreErrorNotice";
import { Empty, Loading, input } from "@/components/ui";
import { publicCore } from "@/lib/public";
import { userCore } from "@/lib/session";
import type { CatalogCard, WalletCard } from "@/lib/types";

import { AddButton } from "./AddButton";

export const metadata = { title: "Add a card · PointProof" };

type Search = Promise<{ q?: string }>;

export default function AddPage({ searchParams }: { searchParams: Search }) {
  return (
    <Suspense fallback={<Loading what="cards" />}>
      <Add searchParams={searchParams} />
    </Suspense>
  );
}

async function Add({ searchParams }: { searchParams: Search }) {
  await connection();
  const q = ((await searchParams).q ?? "").slice(0, 80);
  let catalogue: CatalogCard[];
  let held: WalletCard[];
  try {
    [catalogue, held] = await Promise.all([
      publicCore<CatalogCard[]>(`/api/v1/cards${q ? `?q=${encodeURIComponent(q)}` : ""}`),
      userCore<WalletCard[]>("/api/v1/me/wallet", {}, "/wallet/add"),
    ]);
  } catch (e) {
    return (
      <div className="pt-8">
        <CoreErrorNotice error={e} />
      </div>
    );
  }
  const inWallet = new Set(held.map((h) => h.card.slug));
  return (
    <>
      <section className="py-10">
        <h1 className="font-serif text-xl text-ink">Add a card</h1>
        <p className="mt-2 text-sm text-ink-2">Search by bank or card name.</p>
      </section>
      <form role="search" action="/wallet/add" className="flex gap-2 border-b border-rule pb-6">
        <label htmlFor="q" className="sr-only">
          Search cards by bank or name
        </label>
        <input id="q" name="q" type="search" defaultValue={q} placeholder="Bank or card name" className={input} />
        <button type="submit" className="inline-flex min-h-11 items-center rounded-control border border-rule bg-surface px-4 text-sm font-medium text-ink hover:border-ink-3">
          Search
        </button>
      </form>
      {catalogue.length === 0 ? (
        <Empty>{q ? `No card matches \u201c${q}\u201d.` : "No cards are listed yet."}</Empty>
      ) : (
        <ul aria-label="Cards">
          {catalogue.map((c) => (
            <li key={c.slug} className="flex min-h-14 items-center justify-between gap-4 border-b border-rule py-3">
              <span>
                <span className="block text-sm tracking-wider text-ink-3 [font-variant-caps:all-small-caps]">{c.issuer}</span>
                <span className="block text-base text-ink">{c.name}</span>
              </span>
              {inWallet.has(c.slug) ? (
                <span className="text-sm text-ink-3">In your wallet</span>
              ) : (
                <AddButton slug={c.slug} name={c.name} />
              )}
            </li>
          ))}
        </ul>
      )}
    </>
  );
}
