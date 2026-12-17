"use client";

import Link from "next/link";
import { useEffect, useRef, useState, useTransition } from "react";

import { Notice, button, input, label } from "@/components/ui";
import { CATEGORIES, CHANNELS, words } from "@/lib/categories";
import { formatDate, formatRupeesExact } from "@/lib/format";
import { hostOf } from "@/lib/proof";
import { categorySourceWords, earnedLine, lessLine, stepDelta } from "@/lib/recommend";
import type { CardOption, Recommendation } from "@/lib/types";

import { ask, paidWith, type Purchase } from "./actions";

const CHANNEL_WORDS: Record<string, string> = { online: "Online", offline: "In a shop", upi: "UPI" };

type State =
  | { kind: "idle" }
  | { kind: "error"; error: string; details: string[] }
  | { kind: "ready"; purchase: Purchase; answer: Recommendation };

/** The Ask screen (F5): the purchase form, then the winner as the hero figure and the other cards as ledger rows. */
export function AskForm() {
  const [state, setState] = useState<State>({ kind: "idle" });
  const [pending, start] = useTransition();

  // onSubmit, not a form action: React resets a form after its action runs, which would clear the purchase.
  function submit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = new FormData(e.currentTarget);
    const purchase: Purchase = {
      merchant: String(form.get("merchant") ?? "").trim() || null,
      category: String(form.get("category") ?? "") || null,
      amount: Number(String(form.get("amount") ?? "").replaceAll(",", "")),
      channel: String(form.get("channel") ?? "offline"),
      international: form.get("international") === "on",
    };
    start(async () => {
      const result = await ask(purchase);
      setState(result.ok ? { kind: "ready", purchase, answer: result.answer } : { kind: "error", ...result });
    });
  }

  const needsCategory = state.kind === "ready" && state.answer.needs_category;

  return (
    <>
      <form onSubmit={submit} className="mt-8 grid gap-4 border-b border-rule pb-8 sm:grid-cols-2">
        <div className="sm:col-span-2">
          <label htmlFor="merchant" className={label}>
            Shop or website
          </label>
          <input id="merchant" name="merchant" className={`${input} mt-1`} placeholder="Swiggy, Starbucks, Amazon" autoComplete="off" />
        </div>
        <div>
          <label htmlFor="amount" className={label}>
            Amount in rupees
          </label>
          <input id="amount" name="amount" inputMode="decimal" required className={`${input} mt-1 tabular-nums`} placeholder="1500" />
        </div>
        <div>
          <label htmlFor="channel" className={label}>
            Paid how
          </label>
          <select id="channel" name="channel" defaultValue="offline" className={`${input} mt-1`}>
            {CHANNELS.map((c) => (
              <option key={c} value={c}>
                {CHANNEL_WORDS[c]}
              </option>
            ))}
          </select>
        </div>
        <div>
          <label htmlFor="category" className={label}>
            {needsCategory ? "Category (needed for this shop)" : "Category, if PointProof gets it wrong"}
          </label>
          <select id="category" name="category" defaultValue="" className={`${input} mt-1`} autoFocus={needsCategory}>
            <option value="">Work it out from the shop</option>
            {CATEGORIES.map((c) => (
              <option key={c} value={c}>
                {words(c)}
              </option>
            ))}
          </select>
        </div>
        <label className="flex min-h-11 items-center gap-3 self-end text-sm text-ink-2">
          <input type="checkbox" name="international" className="size-5 accent-accent" />
          Paid in a foreign currency
        </label>
        <div className="sm:col-span-2">
          <button type="submit" className={button.primary} disabled={pending}>
            {pending ? "Comparing your cards…" : "Compare my cards"}
          </button>
        </div>
      </form>

      <div aria-live="polite">
        {state.kind === "error" ? (
          <div className="pt-6">
            <Notice tone="loss" title={state.error}>
              {state.details.length ? <ul>{state.details.map((d) => <li key={d}>{d}</li>)}</ul> : null}
            </Notice>
          </div>
        ) : null}
        {state.kind === "ready" ? <Answer key={JSON.stringify(state.purchase)} purchase={state.purchase} answer={state.answer} /> : null}
      </div>
    </>
  );
}

function Answer({ purchase, answer }: { purchase: Purchase; answer: Recommendation }) {
  const dialog = useRef<HTMLDialogElement>(null);
  const [proof, setProof] = useState<CardOption | null>(null);
  const top = useRef<HTMLDivElement>(null);

  // On a phone the answer sits below the form: bring it into view (instantly when motion is reduced).
  useEffect(() => {
    const reduce = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    top.current?.scrollIntoView({ behavior: reduce ? "auto" : "smooth", block: "start" });
  }, []);

  function show(o: CardOption) {
    setProof(o);
    dialog.current?.showModal();
  }

  if (answer.needs_category) {
    return (
      <div ref={top} className="pt-6">
        <Notice tone="caution" title="PointProof does not know this shop yet">
          Pick its category above and compare again. We never guess a category without telling you.
        </Notice>
      </div>
    );
  }

  const [best, ...rest] = answer.cards;
  const context = [
    answer.merchant_name ?? purchase.merchant,
    words(answer.category ?? ""),
    CHANNEL_WORDS[answer.channel],
    answer.international ? "foreign currency" : null,
  ]
    .filter(Boolean)
    .join(" · ");

  return (
    <>
      <section ref={top} aria-labelledby="best" className="scroll-mt-4 py-8">
        <p className="text-sm text-ink-3">
          {formatRupeesExact(answer.amount)} · {context}
        </p>
        {best ? (
          <>
            <h2 id="best" className="mt-4 font-serif text-lg text-ink">
              Use {best.card.name}
            </h2>
            <button
              type="button"
              onClick={() => show(best)}
              aria-haspopup="dialog"
              className="mt-1 block text-left text-2xl font-medium tracking-tight text-ink tabular-nums underline decoration-ink-3 decoration-dotted decoration-1 underline-offset-8 hover:decoration-ink sm:text-3xl"
            >
              {formatRupeesExact(best.value)}
              <span className="sr-only">, show how this was worked out</span>
            </button>
            <p className="mt-2 text-sm text-ink-3 tabular-nums">{earnedLine(best)}</p>
            <p className="mt-4 max-w-prose text-base text-ink-2">{answer.reason}</p>
            {answer.category_source !== "you" ? (
              <p className="mt-1 text-sm text-ink-3">
                Counted as {words(answer.category ?? "").toLowerCase()}, from {categorySourceWords(answer.category_source)}.
              </p>
            ) : null}
            <PaidButton option={best} purchase={purchase} category={answer.category ?? "other"} />
          </>
        ) : (
          <p id="best" className="mt-4 max-w-prose text-base text-ink-2">
            {answer.reason}{" "}
            {answer.unverified.length === 0 ? (
              <Link href="/wallet/add" className="text-ink underline underline-offset-4">
                Add a card
              </Link>
            ) : null}
          </p>
        )}
      </section>

      {rest.length > 0 || answer.unverified.length > 0 ? (
        <section aria-labelledby="others">
          <h2 id="others" className="border-b border-rule pb-2 font-serif text-lg text-ink">
            Your other cards
          </h2>
          <ul>
            {rest.map((o) => (
              <li key={o.wallet_card_id} className="flex items-start justify-between gap-4 border-b border-rule py-3">
                <div>
                  <p className="text-base text-ink">{o.card.name}</p>
                  <p className="text-sm text-ink-3 tabular-nums">{earnedLine(o)}</p>
                  {o.caps_hit.length > 0 ? <p className="text-sm text-caution">Reward limit reached for this purchase</p> : null}
                </div>
                <div className="text-right">
                  <button
                    type="button"
                    onClick={() => show(o)}
                    aria-haspopup="dialog"
                    className="min-h-11 text-base text-ink tabular-nums underline decoration-ink-3 decoration-dotted decoration-1 underline-offset-4 hover:decoration-ink"
                  >
                    {formatRupeesExact(o.value)}
                    <span className="sr-only">, show how {o.card.name} was worked out</span>
                  </button>
                  <p className="text-sm text-ink-3 tabular-nums">{lessLine(o)}</p>
                </div>
              </li>
            ))}
            {answer.unverified.map((u) => (
              <li key={u.wallet_card_id} className="flex items-start justify-between gap-4 border-b border-rule py-3">
                <div>
                  <p className="text-base text-ink">{u.card.name}</p>
                  <p className="text-sm text-ink-3">{u.why}</p>
                </div>
                <p className="shrink-0 text-sm whitespace-nowrap text-caution">Not verified</p>
              </li>
            ))}
          </ul>
        </section>
      ) : null}

      <dialog
        ref={dialog}
        onClose={() => setProof(null)}
        aria-labelledby="proof-title"
        className="m-0 mt-auto max-h-[85vh] w-full max-w-none overflow-y-auto rounded-t-sheet bg-surface p-0 text-ink shadow-float backdrop:bg-scrim sm:m-auto sm:max-w-lg sm:rounded-sheet"
      >
        {proof ? <ProofSheet option={proof} onClose={() => dialog.current?.close()} /> : null}
      </dialog>
    </>
  );
}

/** How one card's figure was worked out: the engine's steps, the bank's sentences, and the assumptions made. */
function ProofSheet({ option, onClose }: { option: CardOption; onClose: () => void }) {
  return (
    <div className="p-6">
      <div className="flex items-start justify-between gap-4">
        <div>
          <p className="text-sm text-ink-3">{option.card.name}</p>
          <h3 id="proof-title" className="mt-1 text-lg font-medium text-ink tabular-nums">
            {formatRupeesExact(option.value)} <span className="text-sm font-normal text-ink-3">{earnedLine(option)}</span>
          </h3>
        </div>
        <button type="button" onClick={onClose} className={button.quiet} autoFocus>
          Close
        </button>
      </div>

      <ol className="mt-4 border-t border-rule">
        {option.explanation.map((s, i) => (
          <li key={i} className="flex justify-between gap-4 border-b border-rule py-2 text-sm">
            <span className="text-ink-2">{s.description}</span>
            <span className="shrink-0 text-ink tabular-nums">{stepDelta(option, s.delta)}</span>
          </li>
        ))}
      </ol>

      {option.sources.length > 0 ? (
        <div className="mt-4">
          {option.sources.map((q, i) => (
            <figure key={i} className={i > 0 ? "mt-4" : undefined}>
              <blockquote className="font-serif text-base text-ink italic">&ldquo;{q.quote}&rdquo;</blockquote>
              <figcaption className="mt-1 text-sm text-ink-3">
                <a href={q.url} target="_blank" rel="noopener noreferrer" className="text-ink-2 underline underline-offset-4 hover:text-ink">
                  {hostOf(q.url)}
                </a>
                , as read on {formatDate(q.fetched_at)}. Rules version {option.rule_version}.
              </figcaption>
            </figure>
          ))}
        </div>
      ) : (
        <p className="mt-4 text-sm text-ink-2">No bank sentence is stored for these rules.</p>
      )}

      {option.assumptions.length > 0 ? (
        <ul className="mt-4 border-t border-rule pt-3 text-sm text-ink-2">
          {option.assumptions.map((a) => (
            <li key={a} className="py-1">
              {a}
            </li>
          ))}
        </ul>
      ) : null}

      <p className="mt-4 text-sm">
        <Link href={`/cards/${option.card.slug}`} className="text-ink-2 underline underline-offset-4 hover:text-ink">
          All rules for {option.card.name}, and report a problem
        </Link>
      </p>
    </div>
  );
}

function PaidButton({ option, purchase, category }: { option: CardOption; purchase: Purchase; category: string }) {
  const [state, setState] = useState<{ kind: "idle" | "saved" } | { kind: "error"; message: string }>({ kind: "idle" });
  const [pending, start] = useTransition();

  function record() {
    start(async () => {
      const r = await paidWith(option.wallet_card_id, purchase, category);
      setState(r.ok ? { kind: "saved" } : { kind: "error", message: r.error });
    });
  }

  if (state.kind === "saved") {
    return (
      <p role="status" className="mt-6 text-sm text-ink-2">
        Recorded. It now counts towards {option.card.name}&rsquo;s limits.
      </p>
    );
  }
  return (
    <div className="mt-6">
      <button type="button" onClick={record} disabled={pending} className={button.secondary}>
        {pending ? "Recording…" : `I paid with ${option.card.name}`}
      </button>
      {state.kind === "error" ? <p className="mt-2 text-sm text-loss">{state.message}</p> : null}
    </div>
  );
}
