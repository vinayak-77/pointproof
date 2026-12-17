import Link from "next/link";

import { SiteFrame } from "@/components/site";

export default function Home() {
  return (
    <SiteFrame>
      <section className="py-16">
        <h1 className="font-serif text-xl text-ink sm:text-2xl">Credit card rewards, with the bank&rsquo;s own words behind every number.</h1>
        <p className="mt-4 max-w-prose text-base text-ink-2">
          PointProof reads each card&rsquo;s published terms, has a person check every rule against the bank&rsquo;s
          sentence, and shows you that sentence next to the rule.
        </p>
        <p className="mt-8">
          <Link href="/cards" className="inline-flex min-h-11 items-center rounded-control bg-accent px-4 text-sm font-medium text-on-accent hover:opacity-90">
            Browse cards
          </Link>
        </p>
      </section>
    </SiteFrame>
  );
}
