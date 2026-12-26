"use server";

import { revalidatePath } from "next/cache";

import { CoreError } from "@/lib/core";
import { userCore } from "@/lib/session";
import type { Questionnaire } from "@/lib/types";

export type ProfileResult = { ok: true } | { ok: false; error: string; details: string[] };

async function run(fn: () => Promise<unknown>): Promise<ProfileResult> {
  try {
    await fn();
    revalidatePath("/advisor");
    return { ok: true };
  } catch (e) {
    if (e instanceof CoreError) return { ok: false, error: e.body.error, details: e.body.details ?? [] };
    throw e;
  }
}

/** F12-S1: saves the questionnaire; from then on it is the spending profile. */
export async function saveProfile(q: Questionnaire): Promise<ProfileResult> {
  return run(() => userCore("/api/v1/me/profile", { method: "PUT", body: q }));
}

/** Removes the questionnaire, so the profile comes from recorded spends again. */
export async function clearProfile(): Promise<ProfileResult> {
  return run(() => userCore("/api/v1/me/profile", { method: "DELETE" }));
}
