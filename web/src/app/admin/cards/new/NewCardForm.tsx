"use client";

import { useRouter } from "next/navigation";
import { useState, useTransition } from "react";

import { createCard } from "@/app/admin/actions";
import { Notice, button, input, label } from "@/components/ui";
import type { ActionResult } from "@/lib/core";

const NETWORKS = ["visa", "mastercard", "rupay", "amex", "diners"];

export function NewCardForm() {
  const router = useRouter();
  const [pending, start] = useTransition();
  const [result, setResult] = useState<ActionResult | null>(null);

  function submit(form: FormData) {
    const urls = String(form.get("urls") ?? "")
      .split("\n")
      .map((u) => u.trim())
      .filter(Boolean);
    start(async () => {
      const r = await createCard({
        slug: String(form.get("slug") ?? "").trim(),
        issuer: String(form.get("issuer") ?? "").trim(),
        name: String(form.get("name") ?? "").trim(),
        network: String(form.get("network") ?? ""),
        urls,
      });
      setResult(r);
      if (r.ok && r.id) router.push(`/admin/cards/${r.id}`);
    });
  }

  return (
    <form action={submit} className="mt-8 space-y-6">
      <div>
        <label htmlFor="issuer" className={label}>
          Issuer
        </label>
        <input id="issuer" name="issuer" required className={`${input} mt-1`} placeholder="HDFC Bank" />
      </div>
      <div>
        <label htmlFor="name" className={label}>
          Card name
        </label>
        <input id="name" name="name" required className={`${input} mt-1`} placeholder="Regalia Gold" />
      </div>
      <div>
        <label htmlFor="slug" className={label}>
          Slug
        </label>
        <input
          id="slug"
          name="slug"
          required
          pattern="[a-z0-9]+(-[a-z0-9]+)*"
          className={`${input} mt-1`}
          placeholder="hdfc-regalia-gold"
          aria-describedby="slug-help"
        />
        <p id="slug-help" className="mt-1 text-sm text-ink-3">
          Lower case words joined by hyphens. Used in the public URL.
        </p>
      </div>
      <div>
        <label htmlFor="network" className={label}>
          Network
        </label>
        <select id="network" name="network" required className={`${input} mt-1`}>
          {NETWORKS.map((n) => (
            <option key={n} value={n}>
              {n === "rupay" ? "RuPay" : n === "amex" ? "American Express" : n[0].toUpperCase() + n.slice(1)}
            </option>
          ))}
        </select>
      </div>
      <div>
        <label htmlFor="urls" className={label}>
          Terms pages, one URL a line
        </label>
        <textarea
          id="urls"
          name="urls"
          required
          rows={4}
          className={`${input} mt-1 py-2 font-mono text-sm`}
          placeholder="https://www.example-bank.in/cards/regalia-gold/features"
        />
      </div>
      {result && !result.ok ? (
        <Notice tone="loss" title={result.error}>
          {result.details.length ? (
            <ul className="list-disc pl-5">
              {result.details.map((d) => (
                <li key={d}>{d}</li>
              ))}
            </ul>
          ) : null}
        </Notice>
      ) : null}
      <button type="submit" className={button.primary} disabled={pending}>
        {pending ? "Adding…" : "Add card and read its terms"}
      </button>
    </form>
  );
}
