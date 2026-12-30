import type { Metadata } from "next";
import Link from "next/link";
import { connection } from "next/server";
import { Suspense } from "react";

import { PageIntro, ProductIcon } from "@/components/product";
import { SiteFrame } from "@/components/site";
import { Empty, Loading, Notice, button, input } from "@/components/ui";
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
      <div className="pt-8">
        <PageIntro title="Card catalogue" description="Find an Indian credit card and read the reward rules in the bank’s own words." />
      </div>
      <form role="search" action="/cards" className="mt-6 flex gap-2">
        <label htmlFor="q" className="sr-only">Search cards by bank or name</label>
        <input id="q" name="q" type="search" defaultValue={q} placeholder="Bank or card name" className={`${input} min-w-0`} />
        <button type="submit" className={button.primary}>Search</button>
      </form>
      <div className="mt-6 flex flex-wrap items-center justify-between gap-2 border-b border-rule pb-3">
        <p className="text-sm text-ink-2">
          <strong className="text-lg font-medium text-ink tabular-nums">{formatNumber(verified)}</strong>
          {" of "}{formatNumber(cards.length)} {cards.length === 1 ? "card" : "cards"} with verified rules{q ? ` matching “${q}”` : ""}.
        </p>
        {q ? <Link href="/cards" className={button.quiet}>Clear search</Link> : null}
      </div>

      {cards.length === 0 ? (
        <Empty>{q ? `No card matches \u201c${q}\u201d. Try the bank's name alone.` : "No cards are listed yet."}</Empty>
      ) : (
        <ul aria-label="Cards">
          {cards.map((c) => (
            <li key={c.slug} className="border-b border-rule">
              <Link href={`/cards/${c.slug}`} className="group flex min-h-14 items-center gap-3 py-3 hover:bg-surface">
                <span className="min-w-0 flex-1">
                  <span className="block text-xs text-ink-3">{c.issuer}</span>
                  <span className="block text-base font-medium text-ink group-hover:underline group-hover:underline-offset-4">{c.name}</span>
                </span>
                <span className="max-w-[10rem] text-right text-sm">
                  {c.published_version !== null && c.published_at ? (
                    <>
                      <span className="block text-ink-2">Verified</span>
                      <span className="block text-xs text-ink-3">Version {c.published_version}, {formatDate(c.published_at)}</span>
                      {c.last_checked_at ? <span className="block text-xs text-ink-3">Checked {formatDate(c.last_checked_at)}</span> : null}
                    </>
                  ) : (
                    <span className="text-caution">Not yet verified</span>
                  )}
                </span>
                <ProductIcon name="arrow" className="size-4 text-ink-3" />
              </Link>
            </li>
          ))}
        </ul>
      )}
    </>
  );
}
