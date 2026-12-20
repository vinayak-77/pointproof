import Link from "next/link";
import type { ReactNode } from "react";

import { FeedbackLink } from "./FeedbackLink";

// The public frame (F4): a quiet masthead and one column. The signed-in app shell arrives with F3.
export function SiteFrame({ children }: { children: ReactNode }) {
  return (
    <div className="mx-auto max-w-3xl px-4 sm:px-8">
      <header className="flex items-center justify-between gap-6 border-b border-rule py-2">
        <Link href="/" className="inline-flex min-h-11 items-center font-serif text-lg text-ink">
          PointProof
        </Link>
        <nav aria-label="Site" className="flex gap-5">
          <Link href="/cards" className="inline-flex min-h-11 items-center text-sm text-ink-2 hover:text-ink">
            Cards
          </Link>
          <Link href="/wallet" className="inline-flex min-h-11 items-center text-sm text-ink-2 hover:text-ink">
            Your wallet
          </Link>
        </nav>
      </header>
      <main className="pb-16">{children}</main>
      <footer className="flex flex-wrap items-center justify-between gap-x-6 border-t border-rule py-4 text-xs text-ink-3">
        <p className="py-2">
          Rules are read from each bank&rsquo;s published terms and checked by a person before they appear here.
        </p>
        <FeedbackLink />
      </footer>
    </div>
  );
}
