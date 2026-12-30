import Link from "next/link";

import { PageIntro, ProductIcon } from "@/components/product";
import { button } from "@/components/ui";

import { AskForm } from "./AskForm";

export const metadata = { title: "Which card · PointProof" };

export default function AskPage() {
  return (
    <>
      <PageIntro
        title="Which card should I use?"
        description="Tell us what you’re buying. We’ll compare the estimated reward from each card in your wallet."
        action={
          <Link href="/ask/chat" className={`${button.secondary} gap-2`}>
            <ProductIcon name="chat" className="size-4" />
            Or ask in your own words
          </Link>
        }
      />
      <AskForm />
    </>
  );
}
