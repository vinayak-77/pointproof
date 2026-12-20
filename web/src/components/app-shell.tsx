"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { Suspense, type ReactNode } from "react";

import { FeedbackLink } from "./FeedbackLink";

// The signed-in app frame (F3-S2): a top bar on wide screens, a bottom bar on phones (thumb reach at the counter).
// The current-page marking reads the URL, so it sits in <Suspense>: routes with a dynamic segment
// (/notifications/[id]) can then be prerendered with the links unmarked, and the marks stream in (F8 challenge C1).
const NAV: { href: string; label: string; short?: string }[] = [
  { href: "/wallet", label: "Wallet" },
  { href: "/ask", label: "Ask" },
  { href: "/statements", label: "Statements" },
  { href: "/cards", label: "Cards" },
  { href: "/notifications", label: "Notifications", short: "Alerts" },
];

type Variant = "top" | "bottom";

export function AppShell({ children, unread }: { children: ReactNode; unread?: ReactNode }) {
  return (
    <div className="mx-auto max-w-3xl px-4 pb-24 sm:px-8 sm:pb-16">
      <header className="flex items-center justify-between gap-6 border-b border-rule py-2">
        <Link href="/wallet" className="inline-flex min-h-11 items-center font-serif text-lg text-ink">
          PointProof
        </Link>
        <nav aria-label="Main" className="hidden gap-5 sm:flex">
          <Nav variant="top" unread={unread} />
        </nav>
        <Link href="/account" className="inline-flex min-h-11 items-center text-sm text-ink-3 hover:text-ink">
          Account
        </Link>
      </header>
      <main>{children}</main>
      <footer className="mt-12 border-t border-rule py-2 text-xs">
        <FeedbackLink />
      </footer>
      <nav aria-label="Main" className="fixed inset-x-0 bottom-0 border-t border-rule bg-paper sm:hidden">
        <ul className="mx-auto grid max-w-3xl grid-cols-5">
          <Nav variant="bottom" unread={unread} />
        </ul>
      </nav>
    </div>
  );
}

function Nav({ variant, unread }: { variant: Variant; unread?: ReactNode }) {
  return (
    <Suspense fallback={<NavLinks variant={variant} unread={unread} path="" />}>
      <CurrentNav variant={variant} unread={unread} />
    </Suspense>
  );
}

function CurrentNav({ variant, unread }: { variant: Variant; unread?: ReactNode }) {
  return <NavLinks variant={variant} unread={unread} path={usePathname()} />;
}

function NavLinks({ variant, unread, path }: { variant: Variant; unread?: ReactNode; path: string }) {
  const active = (href: string) => path === href || path.startsWith(`${href}/`);
  if (variant === "top") {
    return NAV.map((n) => (
      <Link
        key={n.href}
        href={n.href}
        aria-current={active(n.href) ? "page" : undefined}
        className={`inline-flex min-h-11 items-center text-sm ${active(n.href) ? "text-ink" : "text-ink-3 hover:text-ink"}`}
      >
        {n.label}
        {n.href === "/notifications" ? unread : null}
      </Link>
    ));
  }
  return NAV.map((n) => (
    <li key={n.href}>
      <Link
        href={n.href}
        aria-current={active(n.href) ? "page" : undefined}
        className={`flex min-h-14 items-center justify-center text-xs ${active(n.href) ? "text-ink" : "text-ink-3"}`}
      >
        <span className={active(n.href) ? "border-b border-ink pb-0.5" : "pb-0.5"}>
          {n.short ?? n.label}
          {n.href === "/notifications" ? unread : null}
        </span>
      </Link>
    </li>
  ));
}
