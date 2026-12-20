"use client";

import { useState, useTransition } from "react";

import { button, input, label } from "@/components/ui";
import { QUESTIONNAIRE_FIELDS } from "@/lib/advisor";
import { words } from "@/lib/categories";
import type { Questionnaire, SpendProfile } from "@/lib/types";

import { clearProfile, saveProfile } from "./actions";

/** F12-S1: six monthly amounts. Empty means nothing spent there. */
export function ProfileForm({ profile }: { profile: SpendProfile }) {
  const [open, setOpen] = useState(false);
  const [pending, start] = useTransition();
  const [error, setError] = useState<{ error: string; details: string[] } | null>(null);
  const saved = profile.source === "questionnaire";

  // onSubmit, not a form action, so a refused answer keeps what was typed (F5 challenge C3).
  function submit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const q = Object.fromEntries(
      QUESTIONNAIRE_FIELDS.map((f) => {
        const raw = String(form.get(f) ?? "").replaceAll(",", "").trim();
        return [f, raw === "" ? 0 : Number(raw)];
      }),
    ) as Questionnaire;
    setError(null);
    start(async () => {
      const result = await saveProfile(q);
      if (result.ok) setOpen(false);
      else setError({ error: result.error, details: result.details });
    });
  }

  function clear() {
    setError(null);
    start(async () => {
      const result = await clearProfile();
      if (!result.ok) setError({ error: result.error, details: result.details });
    });
  }

  if (!open) {
    return (
      <div className="mt-4 flex flex-wrap gap-2">
        <button type="button" className={button.secondary} onClick={() => setOpen(true)}>
          {saved ? "Change your answers" : "Fill in the questionnaire"}
        </button>
        {saved ? (
          <button type="button" className={button.quiet} disabled={pending} onClick={clear}>
            Use my recorded spends instead
          </button>
        ) : null}
      </div>
    );
  }

  const current = profile.questionnaire;
  return (
    <form onSubmit={submit} className="mt-4" aria-labelledby="questionnaire-title">
      <p id="questionnaire-title" className="text-sm text-ink-2">
        About how much do you spend a month on each? Leave a box empty for nothing.
      </p>
      <div className="mt-4 grid gap-4 sm:grid-cols-2">
        {QUESTIONNAIRE_FIELDS.map((f) => (
          <div key={f}>
            <label htmlFor={`q-${f}`} className={label}>
              {words(f)}, ₹ a month
            </label>
            <input
              id={`q-${f}`}
              name={f}
              inputMode="decimal"
              autoComplete="off"
              defaultValue={current && current[f] > 0 ? String(current[f]) : ""}
              className={`${input} mt-1 tabular-nums`}
            />
          </div>
        ))}
      </div>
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
      <div className="mt-4 flex gap-2">
        <button type="submit" disabled={pending} className={button.primary}>
          {pending ? "Saving…" : "Compare cards"}
        </button>
        <button type="button" className={button.quiet} onClick={() => setOpen(false)}>
          Cancel
        </button>
      </div>
    </form>
  );
}
