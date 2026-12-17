import type { Metadata } from "next";
import Link from "next/link";
import { connection } from "next/server";
import { Suspense } from "react";

import { SiteFrame } from "@/components/site";
import { Empty, Loading, Notice, input } from "@/components/ui";
import { CoreError } from "@/lib/core";
import { formatDate, formatNumber } from "@/lib/format";
import { publicCore } from "@/lib/public";
import type { CatalogCard } from "@/lib/types";

export const metadata: Metadata = {
  title: "Cards · PointProof",
  description: "Indian credit cards, with every reward rule quoted from the bank's own terms.",
};

type Search = Promise<{ q?: string | string[] }>;

export default function CardsPage({ searchParams }: { searchParams: Search }) {
  return (
    <SiteFrame>
      <Suspense fallback={<Loading what="cards" />}>
        <Catalogue searchParams={searchParams} />
      </Suspense>
    </SiteFrame>
  );
}

async function Catalogue({ searchParams }: { searchParams: Search }) {
  await connection();
  const raw = (await searchParams).q;
  const q = (Array.isArray(raw) ? raw[0] : raw ?? "").slice(0, 80);
  let cards: CatalogCard[];
  try {
    cards = await publicCore<CatalogCard[]>(`/api/v1/cards${q ? `?q=${encodeURIComponent(q)}` : ""}`);
  } catch (e) {
    if (!(e instanceof CoreError)) throw e;
    return (
      <div className="pt-8">
        <Notice tone="loss" title="Cards could not be loaded">
          <p>Try again in a minute.</p>
        </Notice>
      </div>
    );
  }
  const verified = cards.filter((c) => c.published_version !== null).length;

  return (
    <>
      <section className="py-10" aria-labelledby="hero">
        <h1 id="hero" className="font-serif text-xl text-ink">
          Card rules, in the bank&rsquo;s own words
        </h1>
        <p className="mt-6 text-2xl font-medium tracking-tight text-ink tabular-nums sm:text-3xl">
          {formatNumber(verified)}
        </p>
        <p className="text-sm text-ink-2">
          {verified === 1 ? "card has" : "cards have"} verified rules{q ? ` matching \u201c${q}\u201d` : ""}, out of{" "}
          {formatNumber(cards.length)} listed.
        </p>
      </section>

      <form role="search" action="/cards" className="flex gap-2 border-b border-rule pb-6">
        <label htmlFor="q" className="sr-only">
          Search cards by bank or name
        </label>
        <input id="q" name="q" type="search" defaultValue={q} placeholder="Bank or card name" className={input} />
        <button type="submit" className="inline-flex min-h-11 items-center rounded-control border border-rule bg-surface px-4 text-sm font-medium text-ink hover:border-ink-3">
          Search
        </button>
      </form>

      {cards.length === 0 ? (
        <Empty>{q ? `No card matches \u201c${q}\u201d. Try the bank's name alone.` : "No cards are listed yet."}</Empty>
      ) : (
        <ul aria-label="Cards">
          {cards.map((c) => (
            <li key={c.slug} className="border-b border-rule">
              <Link href={`/cards/${c.slug}`} className="flex min-h-14 items-center justify-between gap-4 py-3 hover:bg-surface">
                <span>
                  <span className="block text-sm tracking-wider text-ink-3 [font-variant-caps:all-small-caps]">{c.issuer}</span>
                  <span className="block text-base text-ink">{c.name}</span>
                </span>
                <span className="text-right text-sm">
                  {c.published_version !== null && c.published_at ? (
                    <>
                      <span className="block text-ink-2">Verified</span>
                      <span className="block text-xs text-ink-3">version {c.published_version}, {formatDate(c.published_at)}</span>
                    </>
                  ) : (
                    <span className="text-caution">Not yet verified</span>
                  )}
                </span>
              </Link>
            </li>
          ))}
        </ul>
      )}
    </>
  );
}
