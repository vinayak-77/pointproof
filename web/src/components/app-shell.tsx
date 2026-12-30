"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { Suspense, type ReactNode } from "react";

import { FeedbackLink } from "./FeedbackLink";
import { Brand, ProductIcon, type ProductIconName } from "./product";

const NAV: { href: string; label: string; short?: string; icon: ProductIconName }[] = [
  { href: "/wallet", label: "Wallet", icon: "wallet" },
  { href: "/ask", label: "Best card", icon: "compare" },
  { href: "/statements", label: "Statements", icon: "statement" },
  { href: "/cards", label: "Cards", icon: "cards" },
  { href: "/notifications", label: "Notifications", short: "Alerts", icon: "alert" },
];

export function AppShell({ children, unread }: { children: ReactNode; unread?: ReactNode }) {
  return (
    <div className="mx-auto max-w-6xl px-4 pb-24 sm:px-8 md:pb-8">
      <a href="#main-content" className="sr-only focus:not-sr-only focus:absolute focus:z-10 focus:bg-surface focus:p-3">
        Skip to content
      </a>
      <header className="flex min-h-16 items-center justify-between gap-4 border-b border-rule md:min-h-20">
        <Brand href="/wallet" />
        <Link href="/account" className="inline-flex min-h-11 items-center gap-2 rounded-control px-2 text-sm text-ink-2 hover:bg-surface hover:text-ink">
          <ProductIcon name="account" className="size-4" />
          Account
        </Link>
      </header>

      <div className="md:grid md:grid-cols-[10rem_minmax(0,1fr)] md:gap-8 lg:grid-cols-[12rem_minmax(0,1fr)] lg:gap-12">
        <nav aria-label="Main" className="fixed inset-x-0 bottom-0 z-10 border-t border-rule bg-surface pb-[env(safe-area-inset-bottom)] md:static md:self-start md:border-0 md:bg-transparent md:pt-8 md:pb-0">
          <Suspense fallback={<NavLinks unread={unread} path="" />}>
            <CurrentNav unread={unread} />
          </Suspense>
        </nav>
        <div className="min-w-0 pt-6 md:border-l md:border-rule md:pt-8 md:pl-8 lg:pl-12">
          <main id="main-content">{children}</main>
          <footer className="mt-12 border-t border-rule py-2 text-xs">
            <FeedbackLink />
          </footer>
        </div>
      </div>
    </div>
  );
}

function CurrentNav({ unread }: { unread?: ReactNode }) {
  return <NavLinks unread={unread} path={usePathname()} />;
}

function NavLinks({ unread, path }: { unread?: ReactNode; path: string }) {
  return (
    <ul className="mx-auto grid max-w-3xl grid-cols-5 md:gap-1 md:grid-cols-1">
      {NAV.map((item) => {
        const active = path === item.href || path.startsWith(`${item.href}/`);
        return (
          <li key={item.href} className="min-w-0">
            <Link
              href={item.href}
              aria-current={active ? "page" : undefined}
              className={`relative flex min-h-14 flex-col items-center justify-center gap-1 rounded-control text-xs md:min-h-11 md:flex-row md:justify-start md:gap-2 md:px-3 md:text-sm ${active ? "bg-accent-soft font-medium text-ink" : "text-ink-2 hover:bg-surface hover:text-ink"}`}
            >
              <ProductIcon name={item.icon} className="size-5 md:size-4" />
              {item.short ? <><span className="md:hidden">{item.short}</span><span className="hidden md:inline">{item.label}</span></> : item.label}
              {item.href === "/notifications" && unread ? (
                <span className="absolute top-1 right-1 text-xs md:static">{unread}</span>
              ) : null}
            </Link>
          </li>
        );
      })}
    </ul>
  );
}
