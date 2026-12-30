"use client";

import Link from "next/link";
import { useState, useTransition } from "react";

import { ProductIcon } from "@/components/product";
import { button, input, label } from "@/components/ui";
import type { CardTargets, PointsLot, WalletCard } from "@/lib/types";
import { monthName, settingsLine, words } from "@/lib/wallet";

import { removeCard, saveSettings, type Settings } from "./actions";
import { PointsLots } from "./PointsLots";
import { Targets } from "./Targets";

const num = (v: string) => (v.trim() === "" ? null : Number(v));

/** A wallet card: the card object, its settings line, and an edit form behind a button. */
export function WalletItem({
  card,
  lots = [],
  targets,
}: {
  card: WalletCard;
  lots?: PointsLot[];
  targets?: CardTargets;
}) {
  const [editing, setEditing] = useState(false);
  const [pending, start] = useTransition();
  const [error, setError] = useState<{ error: string; details: string[] } | null>(null);
  const year = new Date().getFullYear();

  function save(form: FormData) {
    const s: Settings = {
      nickname: String(form.get("nickname") ?? "").trim() || null,
      statement_day: num(String(form.get("statement_day") ?? "")),
      anniversary_month: num(String(form.get("anniversary_month") ?? "")),
      anniversary_year: num(String(form.get("anniversary_year") ?? "")),
      preferred_redemption: String(form.get("preferred_redemption") ?? "") || null,
    };
    setError(null);
    start(async () => {
      const result = await saveSettings(card.id, s);
      if (result.ok) setEditing(false);
      else setError({ error: result.error, details: result.details });
    });
  }

  function remove() {
    start(async () => {
      const result = await removeCard(card.id);
      if (!result.ok) setError({ error: result.error, details: result.details });
    });
  }

  return (
    <li className="grid gap-4 border-b border-rule py-6 sm:grid-cols-[minmax(11rem,0.7fr)_minmax(0,1fr)] sm:gap-6">
      <Link
        href={`/cards/${card.card.slug}`}
        className="group flex aspect-[85.6/54] w-full max-w-72 flex-col justify-between self-start rounded-sheet border border-rule bg-surface p-4 hover:border-ink-3"
      >
        <span className="flex items-center justify-between gap-2 border-b border-rule pb-2 text-sm text-ink-2">
          {card.card.issuer} <ProductIcon name="cards" className="size-4" />
        </span>
        <span className="mt-2">
          <span className="block text-lg font-medium leading-tight text-ink [overflow-wrap:anywhere]">{card.card.name}</span>
          {card.nickname ? <span className="mt-1 block text-sm text-ink-3 [overflow-wrap:anywhere]">{card.nickname}</span> : null}
        </span>
        <span className="mt-3 flex items-center gap-2 text-sm text-ink-2 group-hover:underline group-hover:underline-offset-4">
          View bank terms <ProductIcon name="arrow" className="size-4" />
        </span>
      </Link>

      <div>
        <p className="font-medium text-ink">Card settings</p>
        <p className="mt-1 text-sm text-ink-2">{settingsLine(card).join(". ")}.</p>
        {card.card.published_version === null ? (
          <p className="mt-1 text-sm text-caution">This card&rsquo;s rules are not verified yet.</p>
        ) : null}

        {!editing ? (
          <div className="mt-3 flex flex-wrap gap-2">
            <button type="button" className={button.secondary} onClick={() => setEditing(true)}>
              Edit details
            </button>
            <button type="button" className={button.quiet} disabled={pending} onClick={() => {
              if (window.confirm(`Remove ${card.card.name} from your wallet?`)) remove();
            }}>
              Remove
            </button>
          </div>
        ) : (
          <form action={save} className="mt-4 grid max-w-md gap-4" aria-label={`Details for ${card.card.name}`}>
            <div>
              <label htmlFor={`nick-${card.id}`} className={label}>
                Nickname (optional, never a card number)
              </label>
              <input id={`nick-${card.id}`} name="nickname" defaultValue={card.nickname ?? ""} maxLength={40} className={input} />
            </div>
            <div>
              <label htmlFor={`day-${card.id}`} className={label}>
                Statement day
              </label>
              <input
                id={`day-${card.id}`}
                name="statement_day"
                type="number"
                min={1}
                max={31}
                inputMode="numeric"
                defaultValue={card.statement_day ?? ""}
                className={input}
              />
            </div>
            <fieldset className="grid min-w-0 grid-cols-2 gap-3">
              <legend className={`${label} mb-1`}>Card anniversary</legend>
              <select name="anniversary_month" aria-label="Anniversary month" defaultValue={card.anniversary_month ?? ""} className={input}>
                <option value="">Month</option>
                {Array.from({ length: 12 }, (_, i) => (
                  <option key={i + 1} value={i + 1}>
                    {monthName(i + 1)}
                  </option>
                ))}
              </select>
              <input
                name="anniversary_year"
                aria-label="Anniversary year"
                type="number"
                min={1990}
                max={year}
                placeholder="Year"
                defaultValue={card.anniversary_year ?? ""}
                className={input}
              />
            </fieldset>
            {card.redemption_options.length > 0 ? (
              <div>
                <label htmlFor={`red-${card.id}`} className={label}>
                  How you redeem points
                </label>
                <select id={`red-${card.id}`} name="preferred_redemption" defaultValue={card.preferred_redemption ?? ""} className={input}>
                  <option value="">Not set</option>
                  {card.redemption_options.map((o) => (
                    <option key={o} value={o}>
                      {words(o)}
                    </option>
                  ))}
                </select>
              </div>
            ) : null}
            <div className="flex gap-2">
              <button type="submit" disabled={pending} className={button.primary}>
                {pending ? "Saving…" : "Save"}
              </button>
              <button type="button" className={button.quiet} onClick={() => setEditing(false)}>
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
        <Targets card={card} targets={targets} />
        {card.card.published_version ? (
          <p className="mt-4">
            <Link
              href={`/wallet/${card.id}/verdict`}
              className="inline-flex min-h-11 items-center text-sm text-ink-2 underline-offset-4 hover:text-ink hover:underline"
            >
              Keep, downgrade or cancel this card?
            </Link>
          </p>
        ) : null}
        {card.earns_points || lots.length > 0 ? <PointsLots card={card} lots={lots} /> : null}
      </div>
    </li>
  );
}
