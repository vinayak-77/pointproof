"use client";

import Link from "next/link";
import { useEffect, useRef, useState, useTransition } from "react";

import { ProductIcon } from "@/components/product";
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
  const categorySelect = useRef<HTMLSelectElement>(null);

  useEffect(() => {
    if (needsCategory && !pending) categorySelect.current?.focus();
  }, [needsCategory, pending, state]);

  return (
    <div className="mt-6 grid items-start gap-6 lg:grid-cols-[minmax(0,0.9fr)_minmax(0,1.1fr)]">
      <section aria-labelledby="purchase-heading" className="rounded-sheet border border-rule bg-surface">
        <h2 id="purchase-heading" className="flex items-center gap-2 border-b border-rule px-4 py-3 text-base font-medium sm:px-6">
          <ProductIcon name="compare" className="size-4" />
          Purchase details
        </h2>
        <form onSubmit={submit} className="grid gap-4 p-4 sm:p-6">
          <div>
            <label htmlFor="merchant" className={label}>Shop or website</label>
            <input id="merchant" name="merchant" className={`${input} mt-1`} placeholder="e.g. Swiggy" autoComplete="off" />
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div className="min-w-0">
              <label htmlFor="amount" className={label}>Amount in rupees</label>
              <input id="amount" name="amount" inputMode="decimal" required className={`${input} mt-1 tabular-nums`} placeholder="e.g. 1500" />
            </div>
            <div className="min-w-0">
              <label htmlFor="channel" className={label}>Payment method</label>
              <select id="channel" name="channel" defaultValue="offline" className={`${input} mt-1`}>
                {CHANNELS.map((c) => <option key={c} value={c}>{CHANNEL_WORDS[c]}</option>)}
              </select>
            </div>
          </div>
          <div>
            <label htmlFor="category" className={label}>
              {needsCategory ? "Category (needed for this shop)" : "Category, if PointProof gets it wrong"}
            </label>
            <select
              ref={categorySelect}
              id="category"
              name="category"
              defaultValue=""
              aria-describedby={needsCategory ? "category-hint" : undefined}
              className={`${input} mt-1`}
            >
              <option value="">Use the shop to find a category</option>
              {CATEGORIES.map((c) => <option key={c} value={c}>{words(c)}</option>)}
            </select>
            {needsCategory ? (
              <p id="category-hint" role="status" className="mt-2 text-sm text-caution">
                PointProof does not know this shop yet. Choose a category and compare again.
              </p>
            ) : null}
          </div>
          <label className="-my-1 flex min-h-11 items-center gap-3 text-sm text-ink-2">
            <input type="checkbox" name="international" className="size-5 accent-accent" />
            Paid in a foreign currency
          </label>
          <button type="submit" className={`${button.primary} gap-2`} disabled={pending}>
            {pending ? "Comparing your cards…" : "Compare my cards"}
            {!pending ? <ProductIcon name="arrow" className="size-4" /> : null}
          </button>
        </form>
      </section>

      <div aria-live="polite" aria-busy={pending} className="min-w-0">
        {pending ? <p role="status" className="border-t border-rule py-4 text-sm text-ink-2">Comparing your cards…</p> : null}
        {!pending && state.kind === "idle" ? (
          <div className="border-t border-rule py-4 lg:pt-6">
            <h2 className="flex items-center gap-2 font-serif text-lg">
              <ProductIcon name="quote" className="size-4 text-ink-2" />
              How to read the result
            </h2>
            <p className="mt-2 max-w-prose text-sm text-ink-2">
              Cards are ranked by estimated reward in rupees. Select an amount to see the bank&rsquo;s terms and any limits that apply.
            </p>
          </div>
        ) : null}
        {!pending && state.kind === "error" ? (
          <div className="pt-2">
            <Notice tone="loss" title={state.error}>
              {state.details.length ? <ul>{state.details.map((d) => <li key={d}>{d}</li>)}</ul> : null}
            </Notice>
          </div>
        ) : null}
        {state.kind === "ready" && !needsCategory && (
          <div hidden={pending}>
            <Answer key={JSON.stringify(state.purchase)} purchase={state.purchase} answer={state.answer} pending={pending} />
          </div>
        )}
      </div>
    </div>
  );
}

function Answer({ purchase, answer, pending }: { purchase: Purchase; answer: Recommendation; pending: boolean }) {
  const dialog = useRef<HTMLDialogElement>(null);
  const [proof, setProof] = useState<CardOption | null>(null);
  const result = useRef<HTMLElement>(null);

  useEffect(() => {
    if (pending) return;
    const frame = window.requestAnimationFrame(() => {
      result.current?.focus({ preventScroll: true });
      const reduce = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
      result.current?.scrollIntoView({ behavior: reduce ? "auto" : "smooth", block: "nearest" });
    });
    return () => window.cancelAnimationFrame(frame);
  }, [answer, pending]);

  function show(o: CardOption) {
    setProof(o);
    dialog.current?.showModal();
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
      <section ref={result} tabIndex={-1} aria-labelledby="best" className={`scroll-mt-4 scroll-mb-[calc(4rem+env(safe-area-inset-bottom))] rounded-sheet border border-rule p-4 sm:p-6 md:scroll-mb-4 ${best ? "bg-accent-soft" : "bg-surface"}`}>
        <p className="text-sm text-ink-3">
          {formatRupeesExact(answer.amount)} · {context}
        </p>
        {best ? (
          <>
            <h2 id="best" className="mt-3 font-serif text-xl font-medium tracking-tight text-ink">
              Use {best.card.name}
            </h2>
            <p className="mt-4 text-sm text-ink-2">Estimated reward</p>
            <ProofFigure option={best} onOpen={() => show(best)} hero />
            <p className="mt-2 text-sm text-ink-2 tabular-nums">{earnedLine(best)}</p>
            <p className="mt-2 flex items-center gap-2 text-xs text-ink-2">
              <ProductIcon name="quote" className="size-4" /> Select the amount to see the proof
            </p>
            <StaleTerms option={best} date={answer.date} />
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
        <section aria-labelledby="others" className="mt-6">
          <h2 id="others" className="border-b border-rule pb-2 font-serif text-lg text-ink">
            Your other cards
          </h2>
          <ul>
            {rest.map((o) => (
              <li key={o.wallet_card_id} className="flex items-start justify-between gap-4 border-b border-rule py-3">
                <div>
                  <p className="text-base text-ink">{o.card.name}</p>
                  <p className="text-sm text-ink-3 tabular-nums">{earnedLine(o)}</p>
                  <StaleTerms option={o} date={answer.date} />
                  {o.caps_hit.length > 0 ? <p className="text-sm text-caution">Reward limit reached for this purchase</p> : null}
                </div>
                <div className="text-right">
                  <ProofFigure option={o} onOpen={() => show(o)} />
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

function ProofFigure({ option, onOpen, hero = false }: { option: CardOption; onOpen: () => void; hero?: boolean }) {
  return (
    <button
      type="button"
      onClick={onOpen}
      aria-haspopup="dialog"
      className={`min-h-11 text-ink tabular-nums underline decoration-ink-3 decoration-dotted decoration-1 hover:decoration-ink ${hero ? "block text-left text-2xl font-medium tracking-tight underline-offset-8 sm:text-3xl" : "text-base underline-offset-4"}`}
    >
      {formatRupeesExact(option.value)}
      <span className="sr-only">, {hero ? "show how this was worked out" : `show how ${option.card.name} was worked out`}</span>
    </button>
  );
}

function StaleTerms({ option, date }: { option: CardOption; date: string }) {
  const hasOlderSource = option.sources.some((source) => Date.parse(date) - Date.parse(source.fetched_at) > 30 * 86_400_000);
  return hasOlderSource ? <p className="mt-1 text-sm text-caution">Some source terms were read more than 30 days ago.</p> : null;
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
