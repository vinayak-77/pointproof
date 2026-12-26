import Link from "next/link";
import type { ReactNode } from "react";

// Shared Ledger pieces for the admin. Only theme tokens; no one-off styling in pages.

export const button = {
  primary:
    "inline-flex min-h-11 items-center justify-center rounded-control bg-accent px-4 text-sm font-medium text-on-accent transition-opacity duration-150 ease-out hover:opacity-90 disabled:cursor-not-allowed disabled:opacity-40",
  secondary:
    "inline-flex min-h-11 items-center justify-center rounded-control border border-rule bg-surface px-4 text-sm font-medium text-ink transition-colors duration-150 ease-out hover:border-ink-3 disabled:cursor-not-allowed disabled:opacity-40",
  quiet:
    "inline-flex min-h-11 items-center justify-center rounded-control px-3 text-sm font-medium text-ink-2 underline-offset-4 hover:text-ink hover:underline disabled:cursor-not-allowed disabled:opacity-40",
  danger:
    "inline-flex min-h-11 items-center justify-center rounded-control border border-rule bg-surface px-4 text-sm font-medium text-loss hover:border-loss disabled:cursor-not-allowed disabled:opacity-40",
};

export const input =
  "block min-h-11 w-full rounded-control border border-rule bg-surface px-3 text-base text-ink placeholder:text-ink-3 focus:border-accent";

export const label = "block text-sm text-ink-2";

export function AdminFrame({ children, current }: { children: ReactNode; current?: "cards" | "jobs" | "reports" | "changes" | "feedback" | "invites" }) {
  const nav = (href: string, text: string, active: boolean) => (
    <Link
      href={href}
      aria-current={active ? "page" : undefined}
      className={`inline-flex min-h-11 items-center text-sm whitespace-nowrap ${active ? "text-ink" : "text-ink-3 hover:text-ink"}`}
    >
      {text}
    </Link>
  );
  return (
    <div className="mx-auto max-w-6xl px-4 sm:px-8">
      <header className="flex flex-wrap items-center justify-between gap-x-6 border-b border-rule py-2">
        <Link href="/admin" className="inline-flex min-h-11 items-center font-serif text-lg text-ink">
          PointProof <span className="ml-2 font-sans text-sm text-ink-3">card knowledge</span>
        </Link>
        <nav className="flex flex-wrap gap-x-5" aria-label="Admin">
          {nav("/admin", "Review", current === "cards")}
          {nav("/admin/changes", "Changes", current === "changes")}
          {nav("/admin/reports", "Reports", current === "reports")}
          {nav("/admin/feedback", "Feedback", current === "feedback")}
          {nav("/admin/invites", "Invites", current === "invites")}
          {nav("/admin/jobs", "Failed jobs", current === "jobs")}
          {nav("/admin/cards/new", "Add a card", false)}
        </nav>
      </header>
      <main className="pb-16">{children}</main>
    </div>
  );
}

export function Notice({ tone, title, children }: { tone: "loss" | "caution"; title: string; children?: ReactNode }) {
  return (
    <div role={tone === "loss" ? "alert" : "status"} className="border-l-2 border-current py-1 pl-3 text-sm">
      <p className={tone === "loss" ? "font-medium text-loss" : "font-medium text-caution"}>{title}</p>
      {children ? <div className="mt-1 text-ink-2">{children}</div> : null}
    </div>
  );
}

export function SectionTitle({ children, aside }: { children: ReactNode; aside?: ReactNode }) {
  return (
    <div className="flex items-baseline justify-between gap-4 border-b border-rule pb-2">
      <h2 className="font-serif text-lg text-ink">{children}</h2>
      {aside ? <div className="text-sm text-ink-3">{aside}</div> : null}
    </div>
  );
}

export function Loading({ what }: { what: string }) {
  return (
    <p className="py-6 text-sm text-ink-3" aria-live="polite">
      Loading {what}…
    </p>
  );
}

export function Empty({ children }: { children: ReactNode }) {
  return <p className="py-6 text-sm text-ink-2">{children}</p>;
}

/** Refresh and draft states in words, with colour only as a second signal. */
export function StatusText({ status }: { status: string }) {
  const tone: Record<string, string> = {
    failed: "text-loss",
    rejected_by_validation: "text-loss",
    fetching: "text-caution",
    extracting: "text-caution",
    in_review: "text-caution",
    open: "text-caution",
    done: "text-ink-2",
    unchanged: "text-ink-2",
    approved: "text-accent",
    published: "text-accent",
    rejected: "text-loss",
  };
  const text: Record<string, string> = {
    rejected_by_validation: "invalid draft",
    in_review: "in review",
    retry_wait: "waiting to retry",
  };
  return <span className={tone[status] ?? "text-ink-2"}>{text[status] ?? status.replaceAll("_", " ")}</span>;
}
