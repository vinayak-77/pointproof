import type { ReactNode } from "react";

/** A section of the app that a later feature fills in. Says plainly what it will do; no placeholder text. */
export function Later({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section className="py-10">
      <h1 className="font-serif text-xl text-ink">{title}</h1>
      <p className="mt-2 max-w-prose text-sm text-ink-2">{children}</p>
      <p className="mt-4 text-sm text-ink-3">Not available yet.</p>
    </section>
  );
}
