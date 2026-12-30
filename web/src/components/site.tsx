import Link from "next/link";
import type { ReactNode } from "react";

import { Brand } from "./product";
import { FeedbackLink } from "./FeedbackLink";
import { button } from "./ui";

export function SiteFrame({ children, wide = false }: { children: ReactNode; wide?: boolean }) {
  return (
    <div className="mx-auto max-w-6xl px-4 sm:px-8">
      <a href="#main-content" className="sr-only focus:not-sr-only focus:absolute focus:z-10 focus:bg-surface focus:p-3">
        Skip to content
      </a>
      <header className="flex min-h-16 items-center justify-between gap-3 border-b border-rule sm:min-h-20">
        <Brand href="/" />
        <nav aria-label="Site" className="flex items-center gap-2 sm:gap-6">
          <Link href="/cards" className="inline-flex min-h-11 items-center px-2 text-sm text-ink-2 hover:text-ink">
            Cards
          </Link>
          <Link href="/wallet" className={button.secondary}>Your wallet</Link>
        </nav>
      </header>
      <main id="main-content" className={wide ? "pb-16" : "mx-auto max-w-3xl pb-16"}>{children}</main>
      <footer className="flex flex-wrap items-center justify-between gap-x-6 border-t border-rule py-3 text-xs text-ink-3">
        <p className="py-2">Reward rules are checked against each bank&rsquo;s published terms.</p>
        <FeedbackLink />
      </footer>
    </div>
  );
}
