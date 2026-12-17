"use client";

import { useState, useTransition } from "react";

import { button } from "@/components/ui";

import { addCard } from "../actions";

export function AddButton({ slug, name }: { slug: string; name: string }) {
  const [pending, start] = useTransition();
  const [error, setError] = useState<string | null>(null);
  return (
    <span className="text-right">
      <button
        type="button"
        aria-label={`Add ${name}`}
        className={button.secondary}
        disabled={pending}
        onClick={() =>
          start(async () => {
            const result = await addCard(slug);
            if (result && !result.ok) setError(result.error);
          })
        }
      >
        {pending ? "Adding…" : "Add"}
      </button>
      {error ? (
        <span role="alert" className="mt-1 block text-sm text-loss">
          {error}
        </span>
      ) : null}
    </span>
  );
}
