"use client";

import { useRouter } from "next/navigation";
import { useState, useTransition } from "react";

import { button, input, label } from "@/components/ui";

import { uploadStatement } from "./actions";

type CardOption = { id: number; name: string };

/** F7-S1: card, PDF and the PDF's password if it has one. */
export function UploadForm({ cards }: { cards: CardOption[] }) {
  const router = useRouter();
  const [pending, start] = useTransition();
  const [error, setError] = useState<{ error: string; details: string[] } | null>(null);

  // onSubmit, not a form action, so a refused upload keeps the chosen card and file (F5 challenge C3).
  function submit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    setError(null);
    start(async () => {
      const result = await uploadStatement(form);
      if (result.ok) router.push(`/statements/${result.id}`);
      else setError({ error: result.error, details: result.details });
    });
  }

  return (
    <form onSubmit={submit} className="mt-6 grid gap-4 sm:grid-cols-2" aria-labelledby="upload-title">
      <div>
        <label htmlFor="s-card" className={label}>
          Card
        </label>
        <select id="s-card" name="wallet_card_id" className={`${input} mt-1`} defaultValue={cards[0]?.id}>
          {cards.map((c) => (
            <option key={c.id} value={c.id}>
              {c.name}
            </option>
          ))}
        </select>
      </div>
      <div>
        <label htmlFor="s-file" className={label}>
          Statement PDF, up to 10 MB
        </label>
        <input
          id="s-file"
          name="file"
          type="file"
          accept="application/pdf,.pdf"
          required
          className={`${input} mt-1 py-2 text-sm file:mr-3 file:rounded-control file:border-0 file:bg-paper file:px-3 file:py-1 file:text-sm file:text-ink`}
        />
      </div>
      <div>
        <label htmlFor="s-password" className={label}>
          PDF password, if it has one
        </label>
        <input id="s-password" name="password" type="password" autoComplete="off" className={`${input} mt-1`} />
        <p className="mt-1 text-sm text-ink-3">Kept for one hour to open the file, then deleted.</p>
      </div>
      <div className="flex items-start sm:pt-6">
        <button type="submit" className={button.primary} disabled={pending}>
          {pending ? "Uploading" : "Upload statement"}
        </button>
      </div>
      {error ? (
        <div role="alert" className="text-sm text-loss sm:col-span-2">
          <p>{error.error}</p>
          {error.details.length ? (
            <ul className="mt-1 list-disc pl-5">
              {error.details.map((d) => (
                <li key={d}>{d}</li>
              ))}
            </ul>
          ) : null}
        </div>
      ) : null}
    </form>
  );
}
