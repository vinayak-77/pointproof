import Link from "next/link";
import { connection } from "next/server";
import { Suspense } from "react";

import { CoreErrorNotice } from "@/components/CoreErrorNotice";
import { Loading, button } from "@/components/ui";
import { formatNumber } from "@/lib/format";
import { userCore } from "@/lib/session";
import type { CardTargets, PointsLot, WalletCard } from "@/lib/types";

import { WalletItem } from "./WalletItem";

export const metadata = { title: "Wallet · PointProof" };

export default function WalletPage() {
  return (
    <Suspense fallback={<Loading what="your wallet" />}>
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
      <div className="pt-8">
        <CoreErrorNotice error={e} />
      </div>
    );
  }

  if (cards.length === 0) {
    return (
      <section className="py-12">
        <h1 className="font-serif text-xl text-ink">Add the cards you hold</h1>
        <p className="mt-2 max-w-prose text-sm text-ink-2">
          PointProof answers for your own cards: which one to use, what you earned and what changed. Start with the card
          you use most. We never ask for card numbers.
        </p>
        <Link href="/wallet/add" className={`${button.primary} mt-6`}>
          Add a card
        </Link>
      </section>
    );
  }

  return (
    <>
      <section className="flex items-end justify-between gap-4 py-10" aria-labelledby="hero">
        <div>
          <p id="hero" className="text-sm text-ink-3">
            Cards in your wallet
          </p>
          <p className="mt-1 text-2xl font-medium tracking-tight text-ink tabular-nums sm:text-3xl">{formatNumber(cards.length)}</p>
        </div>
        <div className="flex flex-wrap justify-end gap-2">
          <Link href="/advisor" className={button.quiet}>
            Compare cards
          </Link>
          <Link href="/wallet/add" className={button.secondary}>
            Add a card
          </Link>
        </div>
      </section>
      <ul className="space-y-8">
        {cards.map((c) => (
          <WalletItem
            key={c.id}
            card={c}
            lots={lots.filter((l) => l.wallet_card_id === c.id)}
            targets={targets.find((t) => t.wallet_card_id === c.id)}
          />
        ))}
      </ul>
    </>
  );
}
