"use server";

import { revalidatePath } from "next/cache";
import { redirect } from "next/navigation";

import { CoreError } from "@/lib/core";
import { userCore } from "@/lib/session";

export type WalletResult = { ok: true } | { ok: false; error: string; details: string[] };

async function run(fn: () => Promise<unknown>): Promise<WalletResult> {
  try {
    await fn();
    revalidatePath("/wallet");
    return { ok: true };
  } catch (e) {
    if (e instanceof CoreError) return { ok: false, error: e.body.error, details: e.body.details ?? [] };
    throw e;
  }
}

export async function addCard(slug: string): Promise<WalletResult> {
  const result = await run(() => userCore("/api/v1/me/wallet", { method: "POST", body: { card_slug: slug } }));
  if (result.ok) redirect("/wallet");
  return result;
}

export type Settings = {
  nickname: string | null;
  statement_day: number | null;
  anniversary_month: number | null;
  anniversary_year: number | null;
  preferred_redemption: string | null;
};

export async function saveSettings(id: number, settings: Settings): Promise<WalletResult> {
  return run(() => userCore(`/api/v1/me/wallet/${id}`, { method: "PUT", body: settings }));
}

export async function removeCard(id: number): Promise<WalletResult> {
  return run(() => userCore(`/api/v1/me/wallet/${id}`, { method: "DELETE" }));
}

// F10: points a user holds and when they expire.
export async function addPoints(walletCardId: number, points: number, expiresOn: string): Promise<WalletResult> {
  return run(() =>
    userCore("/api/v1/me/points", { method: "POST", body: { wallet_card_id: walletCardId, points, expires_on: expiresOn } }),
  );
}

export async function removePoints(id: number): Promise<WalletResult> {
  return run(() => userCore(`/api/v1/me/points/${id}`, { method: "DELETE" }));
}
