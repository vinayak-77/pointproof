"use server";

import { revalidatePath } from "next/cache";

import { CoreError } from "@/lib/core";
import { userCore } from "@/lib/session";
import type { StatementSummary } from "@/lib/types";

export type UploadResult = { ok: true; id: number } | { ok: false; error: string; details: string[] };
export type FixResult = { ok: true } | { ok: false; error: string; details: string[] };

function refused(e: unknown): { ok: false; error: string; details: string[] } {
  if (e instanceof CoreError) return { ok: false, error: e.body.error, details: e.body.details ?? [] };
  throw e;
}

/**
 * F7-S1: sends the PDF, the card and the password to core-api as they came. The password is never stored by the
 * web app; core-api keeps it in Redis for an hour for the parser.
 */
export async function uploadStatement(form: FormData): Promise<UploadResult> {
  const out = new FormData();
  const file = form.get("file");
  if (file instanceof File && file.size > 0) out.set("file", file, file.name);
  out.set("wallet_card_id", String(form.get("wallet_card_id") ?? ""));
  const password = String(form.get("password") ?? "");
  if (password) out.set("password", password);
  try {
    const s = await userCore<StatementSummary>("/api/v1/me/statements", { method: "POST", body: out }, "/statements");
    revalidatePath("/statements");
    return { ok: true, id: s.id };
  } catch (e) {
    return refused(e);
  }
}

/** F7-S4: the user's own category for one transaction; core-api also moves its spend and learns the merchant. */
export async function fixCategory(statementId: number, txnId: number, category: string): Promise<FixResult> {
  try {
    await userCore(
      `/api/v1/me/statements/${statementId}/transactions/${txnId}`,
      { method: "PATCH", body: { category } },
      `/statements/${statementId}`,
    );
    revalidatePath(`/statements/${statementId}`);
    return { ok: true };
  } catch (e) {
    return refused(e);
  }
}
