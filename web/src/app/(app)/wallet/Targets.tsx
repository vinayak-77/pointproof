import Link from "next/link";

import { formatRupeeAmount } from "@/lib/format";
import { deadlineNear, deadlineWords, ordered } from "@/lib/targets";
import type { CardTargets, WalletCard } from "@/lib/types";

/**
 * F11: progress towards each milestone and the fee waiver of one wallet card. Every figure comes from core-api
 * (spent, remaining, percent and the comparison); this component only lays them out.
 */
export function Targets({ card, targets }: { card: WalletCard; targets: CardTargets | undefined }) {
  if (!targets) return null;
  const list = ordered(targets.targets);
  return (
    <section className="mt-6" aria-labelledby={`targets-${card.id}`}>
      <h3 id={`targets-${card.id}`} className="border-b border-rule pb-2 text-sm text-ink-2">
        Milestones and fee waiver
      </h3>
      {list.length === 0 ? (
        <p className="py-3 text-sm text-ink-3">{targets.message}</p>
      ) : (
        <ul>
          {list.map((t) => (
            <li key={t.key} className="border-b border-rule py-3">
              <div className="flex items-start justify-between gap-4">
                <div>
                  <p className="text-base text-ink">{t.label}</p>
                  <p className="text-sm text-ink-3">Gets {t.reward}</p>
                </div>
                {t.blocked === null && t.remaining !== null ? (
                  <div className="shrink-0 text-right">
                    <Link
                      href={`/cards/${card.card.slug}`}
                      className="text-base text-ink tabular-nums underline decoration-ink-3 decoration-dotted decoration-1 underline-offset-4 hover:decoration-ink"
                    >
                      {t.reached ? formatRupeeAmount(t.spent ?? 0) : formatRupeeAmount(t.remaining)}
                      <span className="sr-only">, see the bank&rsquo;s terms for this target</span>
                    </Link>
                    <p className="text-sm text-ink-3">{t.reached ? "spent" : "to go"}</p>
                  </div>
                ) : null}
              </div>
              {t.blocked !== null ? (
                <p className="mt-2 text-sm text-ink-3">{t.blocked}</p>
              ) : (
                <>
                  <div
                    role="progressbar"
                    aria-valuemin={0}
                    aria-valuemax={100}
                    aria-valuenow={t.percent}
                    aria-label={`${t.label}: ${t.percent}% spent`}
                    className="mt-3 h-2 w-full rounded-control bg-rule"
                  >
                    <div
                      className={`h-2 rounded-control ${deadlineNear(t) ? "bg-caution" : "bg-accent"}`}
                      style={{ width: `${t.percent}%` }}
                    />
                  </div>
                  <p className="mt-2 flex flex-wrap justify-between gap-x-4 text-sm text-ink-3 tabular-nums">
                    <span>
                      {formatRupeeAmount(t.spent ?? 0)} of {formatRupeeAmount(t.threshold)}
                    </span>
                    <span className={deadlineNear(t) ? "text-caution" : undefined}>{deadlineWords(t)}</span>
                  </p>
                  {t.worth ? <p className="mt-2 max-w-prose text-sm text-ink-2">{t.worth.text}</p> : null}
                </>
              )}
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
