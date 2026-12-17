"use server";

import { CoreError } from "@/lib/core";
import { userCore } from "@/lib/session";
import type { Recommendation } from "@/lib/types";

export type Purchase = {
  merchant: string | null;
  category: string | null;
  amount: number;
  channel: string;
  international: boolean;
};

export type AskResult = { ok: true; answer: Recommendation } | { ok: false; error: string; details: string[] };
export type PaidResult = { ok: true } | { ok: false; error: string; details: string[] };

async function guard<T>(fn: () => Promise<T>): Promise<{ ok: true; value: T } | { ok: false; error: string; details: string[] }> {
  try {
    return { ok: true, value: await fn() };
  } catch (e) {
    if (e instanceof CoreError) return { ok: false, error: e.body.error, details: e.body.details ?? [] };
    throw e;
  }
}

/** Asks core which wallet card earns most for this purchase. Nothing is stored. */
export async function ask(p: Purchase): Promise<AskResult> {
  const r = await guard(() => userCore<Recommendation>("/api/v1/me/recommend", { method: "POST", body: p }, "/ask"));
  return r.ok ? { ok: true, answer: r.value } : r;
}

/** "I paid with this card": records the spend so the card's caps and milestones count it. */
export async function paidWith(walletCardId: number, p: Purchase, category: string): Promise<PaidResult> {
  const r = await guard(() =>
    userCore("/api/v1/me/spends", {
      method: "POST",
      body: { wallet_card_id: walletCardId, amount: p.amount, category, merchant: p.merchant, channel: p.channel, international: p.international },
    }, "/ask"),
  );
  return r.ok ? { ok: true } : r;
}
