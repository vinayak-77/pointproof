"use server";

import { cookies, headers } from "next/headers";

import { CoreError } from "@/lib/core";
import { clientIpFrom, publicCore } from "@/lib/public";
import { ACCESS_COOKIE, userCore } from "@/lib/session";

export type FeedbackResult = { ok: true } | { ok: false; error: string };

/** R1-S3: from a signed-in user it goes with their account; from a visitor, with only the page. */
export async function sendFeedback(page: string, message: string): Promise<FeedbackResult> {
  const text = message.trim();
  if (text.length === 0) return { ok: false, error: "Write a few words first." };
  if (text.length > 2000) return { ok: false, error: "Keep it under 2,000 characters." };
  const body = { page: page.startsWith("/") ? page : "/", message: text };
  try {
    if ((await cookies()).get(ACCESS_COOKIE)) {
      await userCore("/api/v1/me/feedback", { method: "POST", body }, "/feedback");
    } else {
      await publicCore("/api/v1/feedback", { method: "POST", body, clientIp: clientIpFrom(await headers()) });
    }
    return { ok: true };
  } catch (e) {
    if (!(e instanceof CoreError)) throw e;
    if (e.status === 429) return { ok: false, error: "That is a lot of feedback for one day. Try again tomorrow." };
    if (e.status === 400) return { ok: false, error: "This message could not be sent. Check its length." };
    return { ok: false, error: "The message could not be sent. Try again in a minute." };
  }
}
