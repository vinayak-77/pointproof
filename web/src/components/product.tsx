import Link from "next/link";
import type { ReactNode } from "react";

const paths = {
  brand: "M4 5h9a4 4 0 0 1 0 8H8m-4-4v10m7-3 3 3 6-7",
  wallet: "M3 7h16a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7Zm0 0 13-4v4m5 5h-6v4h6",
  compare: "M4 8h15m-4-4 4 4-4 4M20 16H5m4-4-4 4 4 4",
  statement: "M6 3h9l3 3v15H6zM9 10h6m-6 4h6m-6 4h4",
  cards: "M3 7h18v12H3zM3 11h18M7 15h4",
  alert: "M18 8a6 6 0 0 0-12 0c0 7-3 7-3 9h18c0-2-3-2-3-9m-9 12a3 3 0 0 0 6 0",
  account: "M8 8a4 4 0 1 0 8 0 4 4 0 0 0-8 0Zm-4 12a8 8 0 0 1 16 0",
  arrow: "M4 12h15m-6-6 6 6-6 6",
  back: "M20 12H5m6-6-6 6 6 6",
  check: "m5 12 4 4L19 6",
  plus: "M12 5v14M5 12h14",
  chat: "M4 4h16v12H9l-5 4zM8 9h8m-8 3h5",
  quote: "M5 13c0-4 2-6 5-7v3c-2 1-2 2-2 3h3v6H5zm9 0c0-4 2-6 5-7v3c-2 1-2 2-2 3h3v6h-6z",
} as const;

export type ProductIconName = keyof typeof paths;

export function ProductIcon({ name, className = "size-5" }: { name: ProductIconName; className?: string }) {
  return (
    <svg aria-hidden="true" className={`shrink-0 ${className}`} viewBox="0 0 24 24" fill="none" stroke="currentColor"
      strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round">
      <path d={paths[name]} />
    </svg>
  );
}

export function Brand({ href }: { href: string }) {
  return (
    <Link href={href} className="inline-flex min-h-11 shrink-0 items-center gap-2 font-serif text-lg font-medium tracking-tight text-ink">
      <span className="grid size-8 place-items-center rounded-control border border-rule bg-surface text-accent">
        <ProductIcon name="brand" />
      </span>
      PointProof
    </Link>
  );
}

export function PageIntro({
  title, description, action,
}: {
  title: string;
  description?: ReactNode;
  action?: ReactNode;
}) {
  return (
    <header className="flex flex-wrap items-end justify-between gap-x-8 gap-y-4 border-b border-rule pb-6">
      <div>
        <h1 className="font-serif text-xl font-medium tracking-tight text-ink sm:text-2xl">{title}</h1>
        {description ? <p className="mt-2 max-w-prose text-base text-ink-2">{description}</p> : null}
      </div>
      {action}
    </header>
  );
}
