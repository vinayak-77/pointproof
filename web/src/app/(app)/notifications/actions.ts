"use server";

import { revalidatePath } from "next/cache";

import { CoreError } from "@/lib/core";
import { userCore } from "@/lib/session";

export type MarkResult = { ok: true } | { ok: false; error: string };

async function mark(path: string): Promise<MarkResult> {
  try {
    await userCore(path, { method: "POST", body: {} }, "/notifications");
    // The unread count lives in the app layout, so refresh the layout, not just this page.
    revalidatePath("/", "layout");
    return { ok: true };
  } catch (e) {
    if (e instanceof CoreError) return { ok: false, error: e.body.error };
    throw e;
  }
}

export async function markRead(id: number): Promise<MarkResult> {
  return mark(`/api/v1/me/notifications/${id}/read`);
}

export async function markAllRead(): Promise<MarkResult> {
  return mark("/api/v1/me/notifications/read-all");
}
