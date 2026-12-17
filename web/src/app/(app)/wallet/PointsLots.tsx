"use client";

import Link from "next/link";
import { useState, useTransition } from "react";

import { button, input, label } from "@/components/ui";
import { formatNumber, formatRupeesExact } from "@/lib/format";
import { expiresSoon, expiryWords, shownValue } from "@/lib/points";
import { redemptionWords } from "@/lib/recommend";
import type { PointsLot, WalletCard } from "@/lib/types";

import { addPoints, removePoints } from "./actions";

/** F10: the points held on one wallet card, soonest expiry first, and a form to add a lot. */
export function PointsLots({ card, lots }: { card: WalletCard; lots: PointsLot[] }) {
  const [adding, setAdding] = useState(false);
  const [pending, start] = useTransition();
  const [error, setError] = useState<{ error: string; details: string[] } | null>(null);

  // onSubmit, not a form action: React 19 resets a form after an action, which would clear what was typed
  // when core refuses it (F5 challenge C3).
  function add(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const points = Number(String(form.get("points") ?? "").replaceAll(",", "").trim());
    const expiresOn = String(form.get("expires_on") ?? "");
    setError(null);
    start(async () => {
      const result = await addPoints(card.id, points, expiresOn);
      if (result.ok) setAdding(false);
      else setError({ error: result.error, details: result.details });
    });
  }

  function remove(id: number) {
    setError(null);
    start(async () => {
      const result = await removePoints(id);
      if (!result.ok) setError({ error: result.error, details: result.details });
    });
  }

  return (
    <section className="mt-6" aria-labelledby={`points-${card.id}`}>
      <h3 id={`points-${card.id}`} className="border-b border-rule pb-2 text-sm text-ink-2">
        Points and expiry
      </h3>
      {lots.length === 0 ? (
        <p className="py-3 text-sm text-ink-3">Add your points balance and its expiry date to be reminded 60, 30 and 7 days before.</p>
      ) : (
        <ul>
          {lots.map((lot) => {
            const value = shownValue(lot);
            return (
              <li key={lot.id} className="flex items-start justify-between gap-4 border-b border-rule py-3">
                <div>
                  <p className="text-base text-ink tabular-nums">{formatNumber(lot.points)} pts</p>
                  <p className={`text-sm ${expiresSoon(lot) ? "text-caution" : "text-ink-3"}`}>{expiryWords(lot)}</p>
                  <button
                    type="button"
                    className="-ml-1 min-h-11 px-1 text-sm text-ink-3 underline-offset-4 hover:text-ink hover:underline"
                    disabled={pending}
                    onClick={() => remove(lot.id)}
                  >
                    Remove<span className="sr-only"> {formatNumber(lot.points)} points</span>
                  </button>
                </div>
                <div className="text-right">
                  {value ? (
                    <>
                      <Link
                        href={`/cards/${card.card.slug}`}
                        className="text-base text-ink tabular-nums underline decoration-ink-3 decoration-dotted decoration-1 underline-offset-4 hover:decoration-ink"
                      >
                        {formatRupeesExact(value.rupees)}
                        <span className="sr-only">, see the bank&rsquo;s redemption terms</span>
                      </Link>
                      <p className="text-sm text-ink-3">{redemptionWords(value.type)}</p>
                    </>
                  ) : (
                    <p className="max-w-48 text-sm text-ink-3">{lot.unvalued}</p>
                  )}
                </div>
              </li>
            );
          })}
        </ul>
      )}

      {!adding ? (
        <button type="button" className={`${button.secondary} mt-3`} onClick={() => setAdding(true)}>
          Add points
        </button>
      ) : (
        <form onSubmit={add} className="mt-4 grid max-w-md gap-4 sm:grid-cols-2" aria-label={`Points on ${card.card.name}`}>
          <div>
            <label htmlFor={`pts-${card.id}`} className={label}>
              Points
            </label>
            <input id={`pts-${card.id}`} name="points" inputMode="numeric" required className={`${input} mt-1 tabular-nums`} placeholder="12000" />
          </div>
          <div>
            <label htmlFor={`exp-${card.id}`} className={label}>
              Expiry date
            </label>
            <input id={`exp-${card.id}`} name="expires_on" type="date" required className={`${input} mt-1`} />
          </div>
          <div className="flex gap-2 sm:col-span-2">
            <button type="submit" disabled={pending} className={button.primary}>
              {pending ? "Saving…" : "Save points"}
            </button>
            <button type="button" className={button.quiet} onClick={() => setAdding(false)}>
              Cancel
            </button>
          </div>
        </form>
      )}
      {error ? (
        <div role="alert" className="mt-3 text-sm text-loss">
          <p>{error.error.charAt(0).toUpperCase() + error.error.slice(1)}.</p>
          {error.details.length ? (
            <ul className="mt-1 list-inside list-disc">
              {error.details.map((d) => (
                <li key={d}>{d}</li>
              ))}
            </ul>
          ) : null}
        </div>
      ) : null}
    </section>
  );
}
