import Link from "next/link";

import { AskForm } from "./AskForm";

export const metadata = { title: "Which card · PointProof" };

export default function AskPage() {
  return (
    <section className="pt-10" aria-labelledby="ask-title">
      <h1 id="ask-title" className="font-serif text-xl text-ink">
        Which card should I use?
      </h1>
      <p className="mt-2 max-w-prose text-sm text-ink-2">
        Type the shop and the amount. PointProof works out what each of your cards earns, from each bank&rsquo;s own terms.{" "}
        <Link href="/ask/chat" className="text-ink underline underline-offset-4">
          Or ask in your own words
        </Link>
      </p>
      <AskForm />
    </section>
  );
}
