"use client";

import { useRouter } from "next/navigation";
import { useState, useTransition } from "react";

import { addGoldenExample, deleteGoldenExample, refreshCard } from "@/app/admin/actions";
import { Notice, button, input, label } from "@/components/ui";
import { CATEGORIES, CHANNELS, words } from "@/lib/categories";
import type { ActionResult } from "@/lib/core";

function Failure({ result }: { result: ActionResult | null }) {
  if (!result || result.ok) return null;
  return (
    <Notice tone="loss" title={result.error}>
      {result.details.length ? <p>{result.details.join("; ")}</p> : null}
    </Notice>
  );
}

export function RefreshButton({ cardId, busy }: { cardId: number; busy: boolean }) {
  const router = useRouter();
  const [pending, start] = useTransition();
  const [result, setResult] = useState<ActionResult | null>(null);
  return (
    <div className="flex flex-col items-end gap-2">
      <button
        type="button"
        className={button.secondary}
        disabled={pending || busy}
        onClick={() =>
          start(async () => {
            const r = await refreshCard(cardId);
            setResult(r);
            router.refresh();
          })
        }
      >
        {busy ? "Reading the terms…" : pending ? "Starting…" : "Read the terms again"}
      </button>
      <Failure result={result} />
    </div>
  );
}

export function DeleteExampleButton({ id, name }: { id: number; name: string }) {
  const router = useRouter();
  const [pending, start] = useTransition();
  return (
    <button
      type="button"
      className={button.quiet}
      aria-label={`Delete ${name}`}
      disabled={pending}
      onClick={() =>
        start(async () => {
          await deleteGoldenExample(id);
          router.refresh();
        })
      }
    >
      Delete
    </button>
  );
}

export function GoldenExampleForm({ cardId }: { cardId: number }) {
  const router = useRouter();
  const [pending, start] = useTransition();
  const [result, setResult] = useState<ActionResult | null>(null);
  const [formKey, setFormKey] = useState(0);

  function submit(form: FormData) {
    const capKey = String(form.get("cap_key") ?? "").trim();
    const capUsed = String(form.get("cap_used") ?? "").trim();
    const example = {
      name: String(form.get("name") ?? "").trim(),
      purchase: {
        category: String(form.get("category")),
        merchant: String(form.get("merchant") ?? "").trim() || null,
        amount: Number(form.get("amount")),
        date: String(form.get("date")),
        channel: String(form.get("channel")),
        international: form.get("international") === "on",
      },
      state: capKey && capUsed ? { cap_used: { [capKey]: Number(capUsed) } } : null,
      expected_units: Number(form.get("expected_units")),
      source_note: String(form.get("source_note") ?? "").trim(),
    };
    start(async () => {
      const r = await addGoldenExample(cardId, example);
      setResult(r);
      if (r.ok) {
        setFormKey((k) => k + 1);
        router.refresh();
      }
    });
  }

  return (
    <form key={formKey} action={submit} className="mt-8 grid gap-4 sm:grid-cols-2" aria-label="Add a golden example">
      <h3 className="font-serif text-base text-ink sm:col-span-2">Add a golden example</h3>
      <div className="sm:col-span-2">
        <label htmlFor="g-name" className={label}>
          Name
        </label>
        <input id="g-name" name="name" required className={`${input} mt-1`} placeholder="Dining ₹1,500 on a weekday" />
      </div>
      <div>
        <label htmlFor="g-category" className={label}>
          Category
        </label>
        <select id="g-category" name="category" className={`${input} mt-1`}>
          {CATEGORIES.map((c) => (
            <option key={c} value={c}>
              {words(c)}
            </option>
          ))}
        </select>
      </div>
      <div>
        <label htmlFor="g-merchant" className={label}>
          Merchant (optional)
        </label>
        <input id="g-merchant" name="merchant" className={`${input} mt-1`} placeholder="swiggy" />
      </div>
      <div>
        <label htmlFor="g-amount" className={label}>
          Amount in rupees
        </label>
        <input
          id="g-amount"
          name="amount"
          required
          inputMode="decimal"
          pattern="[0-9]+(\.[0-9]{1,2})?"
          className={`${input} mt-1 tabular-nums`}
        />
      </div>
      <div>
        <label htmlFor="g-date" className={label}>
          Date
        </label>
        <input id="g-date" name="date" type="date" required className={`${input} mt-1`} />
      </div>
      <div>
        <label htmlFor="g-channel" className={label}>
          Channel
        </label>
        <select id="g-channel" name="channel" className={`${input} mt-1`}>
          {CHANNELS.map((c) => (
            <option key={c} value={c}>
              {words(c)}
            </option>
          ))}
        </select>
      </div>
      <div className="flex items-end">
        <label className="inline-flex min-h-11 items-center gap-2 text-sm text-ink-2">
          <input type="checkbox" name="international" className="size-4 accent-accent" />
          International purchase
        </label>
      </div>
      <div>
        <label htmlFor="g-cap-key" className={label}>
          Cap already used: cap key (optional)
        </label>
        <input id="g-cap-key" name="cap_key" className={`${input} mt-1 font-mono text-sm`} placeholder="dining-cap" />
      </div>
      <div>
        <label htmlFor="g-cap-used" className={label}>
          Units already used against it
        </label>
        <input id="g-cap-used" name="cap_used" inputMode="numeric" pattern="[0-9]*" className={`${input} mt-1 tabular-nums`} />
      </div>
      <div>
        <label htmlFor="g-expected" className={label}>
          Expected reward units
        </label>
        <input
          id="g-expected"
          name="expected_units"
          required
          inputMode="numeric"
          pattern="[0-9]+"
          className={`${input} mt-1 tabular-nums`}
        />
      </div>
      <div className="sm:col-span-2">
        <label htmlFor="g-note" className={label}>
          Where the answer comes from
        </label>
        <input
          id="g-note"
          name="source_note"
          required
          className={`${input} mt-1`}
          placeholder="Worked example on the features page, section Reward points"
        />
      </div>
      <div className="sm:col-span-2">
        <Failure result={result} />
      </div>
      <div className="sm:col-span-2">
        <button type="submit" className={button.secondary} disabled={pending}>
          {pending ? "Saving…" : "Add example"}
        </button>
      </div>
    </form>
  );
}
