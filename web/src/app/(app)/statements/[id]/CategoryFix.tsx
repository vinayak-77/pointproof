"use client";

import { useState, useTransition } from "react";

import { CATEGORIES, words } from "@/lib/categories";

import { fixCategory } from "../actions";

/** F7-S4: a select that saves as soon as a category is picked. */
export function CategoryFix({
  statementId,
  txnId,
  category,
  description,
}: {
  statementId: number;
  txnId: number;
  category: string | null;
  description: string;
}) {
  const [pending, start] = useTransition();
  const [error, setError] = useState<string | null>(null);

  function change(event: React.ChangeEvent<HTMLSelectElement>) {
    const next = event.currentTarget.value;
    setError(null);
    start(async () => {
      const result = await fixCategory(statementId, txnId, next);
      if (!result.ok) setError(result.error);
    });
  }

  return (
    <span className="inline-flex flex-col">
      <label className="sr-only" htmlFor={`cat-${txnId}`}>
        Category of {description}
      </label>
      <select
        id={`cat-${txnId}`}
        defaultValue={category ?? ""}
        disabled={pending}
        onChange={change}
        className="min-h-11 rounded-control border border-rule bg-surface px-2 text-sm text-ink focus:border-accent disabled:opacity-40"
      >
        {category ? null : <option value="">Choose a category</option>}
        {CATEGORIES.map((c) => (
          <option key={c} value={c}>
            {words(c)}
          </option>
        ))}
      </select>
      {error ? (
        <span role="alert" className="mt-1 text-sm text-loss">
          {error}
        </span>
      ) : null}
    </span>
  );
}
