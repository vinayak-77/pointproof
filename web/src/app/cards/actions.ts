"use server";

import { headers } from "next/headers";

import { CoreError } from "@/lib/core";
import { clientIpFrom, publicCore } from "@/lib/public";

export type ReportResult = { ok: true } | { ok: false; error: string };

/** "Report a problem" on a published rule. core-api checks the rule, the note length and the rate limits. */
export async function reportProblem(slug: string, ruleKey: string, note: string): Promise<ReportResult> {
  const trimmed = note.trim();
  if (trimmed.length === 0) return { ok: false, error: "Say what looks wrong." };
  if (trimmed.length > 500) return { ok: false, error: "Keep it under 500 characters." };
  try {
    await publicCore(`/api/v1/cards/${encodeURIComponent(slug)}/reports`, {
      method: "POST",
      body: { rule_key: ruleKey, note: trimmed },
      clientIp: clientIpFrom(await headers()),
    });
    return { ok: true };
  } catch (e) {
    if (!(e instanceof CoreError)) throw e;
    if (e.status === 429) return { ok: false, error: "Too many reports from here just now. Try again in an hour." };
    if (e.status === 400 || e.status === 404) return { ok: false, error: "This rule can no longer be reported. Reload the page." };
    return { ok: false, error: "The report could not be sent. Try again in a minute." };
  }
}
