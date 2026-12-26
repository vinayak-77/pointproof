import type { Metadata } from "next";
import Link from "next/link";
import { notFound } from "next/navigation";
import { connection } from "next/server";
import { Suspense } from "react";

import { SiteFrame } from "@/components/site";
import { Loading, Notice } from "@/components/ui";
import { isQuiet, materialTypes, ruleChangeWords } from "@/lib/changes";
import { CoreError } from "@/lib/core";
import { formatDate, formatNumber } from "@/lib/format";
import { publicCore } from "@/lib/public";
import type { TermsHistory, TermsVersion } from "@/lib/types";

type Params = Promise<{ slug: string }>;

async function load(slug: string): Promise<TermsHistory | null> {
  try {
    return await publicCore<TermsHistory>(`/api/v1/cards/${encodeURIComponent(slug)}/changes`);
  } catch (e) {
    if (e instanceof CoreError && e.status === 404) return null;
    throw e;
  }
}

export async function generateMetadata({ params }: { params: Params }): Promise<Metadata> {
  await connection();
  const { slug } = await params;
  let history: TermsHistory | null;
  try {
    history = await load(slug);
  } catch {
    return { title: "PointProof" };
  }
  if (!history) notFound();
  return {
    title: `${history.name} terms history · PointProof`,
    description: `Every change to the ${history.name}'s reward terms, dated and quoted from ${history.issuer}'s own documents.`,
  };
}

export default function ChangesPage({ params }: { params: Params }) {
  return (
    <SiteFrame>
      <Suspense fallback={<Loading what="the terms history" />}>
        <History params={params} />
      </Suspense>
    </SiteFrame>
  );
}

async function History({ params }: { params: Params }) {
  await connection();
  const { slug } = await params;
  let history: TermsHistory | null;
  try {
    history = await load(slug);
  } catch (e) {
    if (!(e instanceof CoreError)) throw e;
    return (
      <div className="pt-8">
        <Notice tone="loss" title="The terms history could not be loaded">
          <p>Try again in a minute.</p>
        </Notice>
      </div>
    );
  }
  if (!history) notFound();
  const changes = history.versions.filter((v) => !isQuiet(v)).length;

  return (
    <article>
      <header className="py-10">
        <p className="text-sm tracking-wider text-ink-3 [font-variant-caps:all-small-caps]">{history.issuer}</p>
        <h1 className="mt-1 font-serif text-xl text-ink sm:text-2xl">{history.name}: terms history</h1>
        <p className="mt-3 max-w-prose text-sm text-ink-2">
          {history.versions.length === 0
            ? "No version of this card's rules has been published yet."
            : changes === 0
              ? `${formatNumber(history.versions.length)} published ${history.versions.length === 1 ? "version" : "versions"}, no changes to the terms yet.`
              : `The terms have changed ${changes === 1 ? "once" : `${formatNumber(changes)} times`} since we first checked them. Every sentence below is quoted from ${history.issuer}'s own page.`}{" "}
          <Link href={`/cards/${history.slug}`} className="text-ink underline underline-offset-4">
            Current rules
          </Link>
        </p>
      </header>
      <ol>
        {history.versions.map((v) => (
          <VersionEntry key={v.version} version={v} first={v === history.versions.at(-1)} />
        ))}
      </ol>
    </article>
  );
}

function VersionEntry({ version, first }: { version: TermsVersion; first: boolean }) {
  const types = materialTypes(version.change_types);
  return (
    <li className="border-t border-rule py-8" aria-labelledby={`v${version.version}`}>
      <div className="flex flex-wrap items-baseline justify-between gap-x-4">
        <h2 id={`v${version.version}`} className="text-base font-medium text-ink">
          Version {version.version}
          {version.current ? <span className="font-normal text-ink-3">, current</span> : null}
        </h2>
        <p className="text-sm text-ink-3">Published {formatDate(version.published_at)}</p>
      </div>
      {types.length > 0 ? <p className="mt-1 text-sm text-ink-2">Changed: {types.join(", ")}</p> : null}
      {version.summaries.length > 0 ? (
        <ul className="mt-4 max-w-prose list-disc space-y-1 pl-5 text-base text-ink">
          {version.summaries.map((s) => (
            <li key={s}>{s}</li>
          ))}
        </ul>
      ) : null}
      {version.rules.length > 0 ? (
        <dl className="mt-6 space-y-5">
          {version.rules.map((r) => (
            <div key={r.rule_key}>
              <dt className="text-sm text-ink-2">{ruleChangeWords(r.change)}</dt>
              <dd className="mt-2 grid gap-3 sm:grid-cols-2 sm:gap-6">
                <Quote label="Before" text={r.old_quote} muted />
                <Quote label="Now" text={r.new_quote} />
              </dd>
            </div>
          ))}
        </dl>
      ) : null}
      {isQuiet(version) ? (
        <p className="mt-2 text-sm text-ink-3">
          {first ? "The first version we published." : "Published again with no change to the bank's sentences."}
        </p>
      ) : null}
    </li>
  );
}

function Quote({ label, text, muted }: { label: string; text: string | null; muted?: boolean }) {
  return (
    <figure>
      <figcaption className="text-xs text-ink-3">{label}</figcaption>
      {text ? (
        <blockquote className={`mt-1 font-serif text-sm italic ${muted ? "text-ink-3" : "text-ink"}`}>
          &ldquo;{text}&rdquo;
        </blockquote>
      ) : (
        <p className="mt-1 text-sm text-ink-3">{muted ? "Not in the earlier terms" : "No longer in the terms"}</p>
      )}
    </figure>
  );
}
