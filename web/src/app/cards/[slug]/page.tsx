import type { Metadata } from "next";
import Link from "next/link";
import { notFound } from "next/navigation";
import { connection } from "next/server";
import { Suspense } from "react";

import { SiteFrame } from "@/components/site";
import { Loading, Notice } from "@/components/ui";
import { CoreError } from "@/lib/core";
import { formatDate } from "@/lib/format";
import { isStale, sourcesByRule } from "@/lib/proof";
import { publicCore } from "@/lib/public";
import { describeRules } from "@/lib/rules";
import type { CardPage as Page } from "@/lib/types";

import { RuleLedger } from "./RuleLedger";

type Params = Promise<{ slug: string }>;

async function load(slug: string): Promise<Page | null> {
  try {
    return await publicCore<Page>(`/api/v1/cards/${encodeURIComponent(slug)}`);
  } catch (e) {
    if (e instanceof CoreError && e.status === 404) return null;
    throw e;
  }
}

export async function generateMetadata({ params }: { params: Params }): Promise<Metadata> {
  await connection();
  const { slug } = await params;
  let page: Page | null;
  try {
    page = await load(slug);
  } catch {
    return { title: "PointProof" };
  }
  if (!page) notFound();
  const { card } = page;
  return {
    title: `${card.name} reward rules · PointProof`,
    description: page.published
      ? `Every reward rule of the ${card.name}, quoted from ${card.issuer}'s own terms, version ${page.published.version}.`
      : `${card.name} by ${card.issuer}. Its rules have not been verified yet.`,
  };
}

export default function CardPage({ params }: { params: Params }) {
  return (
    <SiteFrame>
      <Suspense fallback={<Loading what="the card" />}>
        <Card params={params} />
      </Suspense>
    </SiteFrame>
  );
}

async function Card({ params }: { params: Params }) {
  await connection();
  const { slug } = await params;
  let page: Page | null;
  try {
    page = await load(slug);
  } catch (e) {
    if (!(e instanceof CoreError)) throw e;
    return (
      <div className="pt-8">
        <Notice tone="loss" title="This card could not be loaded">
          <p>Try again in a minute.</p>
        </Notice>
      </div>
    );
  }
  if (!page) notFound();
  const { card, published } = page;

  return (
    <article>
      <header className="py-10">
        <p className="text-sm tracking-wider text-ink-3 [font-variant-caps:all-small-caps]">{card.issuer}</p>
        <h1 className="mt-1 font-serif text-xl text-ink sm:text-2xl">{card.name}</h1>
        {published ? (
          <p className="mt-3 text-sm text-ink-2">
            Rules version {published.version}, published {formatDate(published.published_at)}
            {card.last_checked_at ? <>. Terms last checked {formatDate(card.last_checked_at)}.</> : "."}{" "}
            <Link href={`/cards/${card.slug}/changes`} className="text-ink underline underline-offset-4">
              Terms history
            </Link>
          </p>
        ) : null}
      </header>

      {!published ? (
        <section aria-labelledby="unverified" className="border-t border-rule py-8">
          <h2 id="unverified" className="text-base font-medium text-caution">
            Rules not yet verified
          </h2>
          <p className="mt-2 max-w-prose text-sm text-ink-2">
            We have not finished checking this card&rsquo;s terms against {card.issuer}&rsquo;s documents, so we show no
            numbers for it yet. Every rule appears here only after a person has matched it to the bank&rsquo;s own
            sentence.
          </p>
        </section>
      ) : (
        <>
          {isStale(card.last_checked_at, new Date()) ? (
            <div className="pb-6">
              <Notice tone="caution" title="These terms may be out of date">
                <p>The bank&rsquo;s documents were last checked more than 30 days ago.</p>
              </Notice>
            </div>
          ) : null}
          <RuleLedger
            slug={card.slug}
            version={published.version}
            rows={describeRules(published.rules)}
            sources={Object.fromEntries(sourcesByRule(published.sources))}
          />
        </>
      )}
    </article>
  );
}
