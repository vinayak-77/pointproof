"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import type { ReactNode } from "react";

// The signed-in app frame (F3-S2): a top bar on wide screens, a bottom bar on phones (thumb reach at the counter).
const NAV: { href: string; label: string; short?: string }[] = [
  { href: "/wallet", label: "Wallet" },
  { href: "/ask", label: "Ask" },
  { href: "/statements", label: "Statements" },
  { href: "/cards", label: "Cards" },
  { href: "/notifications", label: "Notifications", short: "Alerts" },
];

export function AppShell({ children }: { children: ReactNode }) {
  const path = usePathname();
  const active = (href: string) => path === href || path.startsWith(`${href}/`);
  return (
    <div className="mx-auto max-w-3xl px-4 pb-24 sm:px-8 sm:pb-16">
      <header className="flex items-center justify-between gap-6 border-b border-rule py-2">
        <Link href="/wallet" className="inline-flex min-h-11 items-center font-serif text-lg text-ink">
          PointProof
        </Link>
        <nav aria-label="Main" className="hidden gap-5 sm:flex">
          {NAV.map((n) => (
            <Link
              key={n.href}
              href={n.href}
              aria-current={active(n.href) ? "page" : undefined}
              className={`inline-flex min-h-11 items-center text-sm ${active(n.href) ? "text-ink" : "text-ink-3 hover:text-ink"}`}
            >
              {n.label}
            </Link>
          ))}
        </nav>
        <Link
          href="/account"
          aria-current={active("/account") ? "page" : undefined}
          className="inline-flex min-h-11 items-center text-sm text-ink-3 hover:text-ink"
        >
          Account
        </Link>
      </header>
      <main>{children}</main>
      <nav aria-label="Main" className="fixed inset-x-0 bottom-0 border-t border-rule bg-paper sm:hidden">
        <ul className="mx-auto grid max-w-3xl grid-cols-5">
          {NAV.map((n) => (
            <li key={n.href}>
              <Link
                href={n.href}
                aria-current={active(n.href) ? "page" : undefined}
                className={`flex min-h-14 items-center justify-center text-xs ${active(n.href) ? "text-ink" : "text-ink-3"}`}
              >
                <span className={active(n.href) ? "border-b border-ink pb-0.5" : "pb-0.5"}>{n.short ?? n.label}</span>
              </Link>
            </li>
          ))}
        </ul>
      </nav>
    </div>
  );
}
