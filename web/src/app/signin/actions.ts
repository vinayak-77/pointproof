"use server";

import { headers } from "next/headers";
import { redirect } from "next/navigation";

import { CoreError } from "@/lib/core";
import { clientIpFrom } from "@/lib/public";
import { authCore, safeNext, saveSession, type SessionResponse } from "@/lib/session";

export type StepResult = { ok: true } | { ok: false; error: string };

function message(e: unknown): string {
  if (!(e instanceof CoreError)) throw e;
  if (e.status === 503) return "Sign-in is not available right now. Try again in a minute.";
  const detail = e.body.details?.length ? ` (${e.body.details.join("; ")})` : "";
  const text = e.body.error.charAt(0).toUpperCase() + e.body.error.slice(1);
  return `${text}${detail}.`;
}

export async function sendCode(email: string): Promise<StepResult> {
  try {
    await authCore("email/start", { email }, clientIpFrom(await headers()));
    return { ok: true };
  } catch (e) {
    return { ok: false, error: message(e) };
  }
}

export async function checkCode(email: string, code: string, next: string): Promise<StepResult> {
  let session: SessionResponse;
  try {
    session = await authCore<SessionResponse>("email/verify", { email, code });
  } catch (e) {
    return { ok: false, error: message(e) };
  }
  await saveSession(session);
  redirect(safeNext(next));
}

export async function googleSignIn(idToken: string, next: string): Promise<StepResult> {
  let session: SessionResponse;
  try {
    session = await authCore<SessionResponse>("google", { id_token: idToken });
  } catch (e) {
    return { ok: false, error: message(e) };
  }
  await saveSession(session);
  redirect(safeNext(next));
}
