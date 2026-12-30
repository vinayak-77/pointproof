import Link from "next/link";
import { connection } from "next/server";
import { Suspense } from "react";

import { CoreErrorNotice } from "@/components/CoreErrorNotice";
import { PageIntro, ProductIcon } from "@/components/product";
import { Loading, button } from "@/components/ui";
import { formatNumber } from "@/lib/format";
import { userCore } from "@/lib/session";
import type { CardTargets, PointsLot, WalletCard } from "@/lib/types";

import { WalletItem } from "./WalletItem";

export const metadata = { title: "Wallet · PointProof" };

export default function WalletPage() {
  return (
    <Suspense fallback={<><PageIntro title="Your wallet" /><Loading what="your wallet" /></>}>
      <Wallet />
    </Suspense>
  );
}

async function Wallet() {
  await connection();
  let cards: WalletCard[];
  let lots: PointsLot[];
  let targets: CardTargets[];
  try {
    [cards, lots, targets] = await Promise.all([
      userCore<WalletCard[]>("/api/v1/me/wallet", {}, "/wallet"),
      userCore<PointsLot[]>("/api/v1/me/points", {}, "/wallet"),
      userCore<CardTargets[]>("/api/v1/me/targets", {}, "/wallet"),
    ]);
  } catch (e) {
    return (
      <>
        <PageIntro title="Your wallet" />
        <div className="pt-6"><CoreErrorNotice error={e} /></div>
      </>
    );
  }

  if (cards.length === 0) {
    return (
      <>
        <PageIntro title="Your wallet" description="Manage the cards you use and the rewards they earn." />
        <section className="mt-6 grid items-center gap-6 rounded-sheet border border-rule bg-surface p-4 sm:grid-cols-[1fr_auto] sm:p-6">
          <div>
            <ProductIcon name="wallet" className="mb-3 size-7 text-ink-2" />
            <h2 className="font-serif text-xl font-medium text-ink">Add the cards you hold</h2>
            <p className="mt-2 max-w-prose text-sm text-ink-2">
              Start with the card you use most. PointProof needs the card name to compare rewards. No card number is required.
            </p>
          </div>
          <Link href="/wallet/add" className={`${button.primary} w-fit gap-2`}>
            <ProductIcon name="plus" className="size-4" /> Add a card
          </Link>
        </section>
      </>
    );
  }

  return (
    <>
      <PageIntro
        title="Your wallet"
        description="Manage your cards, points and renewal decisions."
        action={
          <Link href="/wallet/add" className={`${button.secondary} gap-2`}>
            <ProductIcon name="plus" className="size-4" /> Add a card
          </Link>
        }
      />
      <section aria-label="Wallet overview" className="my-6 flex flex-wrap items-center justify-between gap-4 rounded-sheet border border-rule bg-surface p-4 sm:p-6">
        <div>
          <p className="text-sm text-ink-2">{cards.length === 1 ? "Card in your wallet" : "Cards in your wallet"}</p>
          <p className="mt-1 text-2xl font-medium tracking-tight tabular-nums sm:text-3xl">{formatNumber(cards.length)}</p>
        </div>
        <Link href="/ask" className={`${button.primary} gap-2`}>
          Find my best card <ProductIcon name="arrow" className="size-4" />
        </Link>
      </section>
      <section aria-labelledby="wallet-cards">
        <div className="flex flex-wrap items-center justify-between gap-x-4 border-b border-rule">
          <h2 id="wallet-cards" className="font-serif text-xl font-medium tracking-tight">Your cards</h2>
          <Link href="/advisor" className={`${button.quiet} gap-2`}>
            Compare cards <ProductIcon name="arrow" className="size-4" />
          </Link>
        </div>
        <ul>
          {cards.map((c) => (
            <WalletItem
              key={c.id}
              card={c}
              lots={lots.filter((l) => l.wallet_card_id === c.id)}
              targets={targets.find((t) => t.wallet_card_id === c.id)}
            />
          ))}
        </ul>
      </section>
    </>
  );
}
