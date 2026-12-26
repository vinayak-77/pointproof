"use server";

import { attempt, core, type ActionResult } from "@/lib/core";
import type { Json } from "@/lib/types";

// Every admin change goes through these server actions, so the admin token stays on the server.

function reviewer(): string {
  return process.env.ADMIN_UI_USER || "admin";
}

export async function createCard(input: {
  slug: string;
  issuer: string;
  name: string;
  network: string;
  urls: string[];
}): Promise<ActionResult & { id?: number }> {
  let id: number | undefined;
  const result = await attempt(async () => {
    const created = await core<{ card_id: number }>("/admin/cards", {
      method: "POST",
      body: { ...input, urls: input.urls.map((url) => ({ url })) },
    });
    id = created.card_id;
  });
  return { ...result, id };
}

export async function refreshCard(cardId: number) {
  return attempt(() => core(`/admin/cards/${cardId}/refresh`, { method: "POST", body: { requested_by: reviewer() } }));
}

export async function decideItem(itemId: number, approve: boolean, note: string) {
  return attempt(() =>
    core(`/admin/review/items/${itemId}/${approve ? "approve" : "reject"}`, {
      method: "POST",
      body: { reviewer: reviewer(), note: note || null },
    }),
  );
}

export async function saveRules(draftId: number, rules: Json, note: string) {
  return attempt(() =>
    core(`/admin/review/drafts/${draftId}/rules`, { method: "PUT", body: { reviewer: reviewer(), rules, note } }),
  );
}

export async function rejectDraft(draftId: number, note: string) {
  return attempt(() =>
    core(`/admin/review/drafts/${draftId}/reject`, { method: "POST", body: { reviewer: reviewer(), note } }),
  );
}

export async function publishDraft(draftId: number) {
  return attempt(() => core(`/admin/review/drafts/${draftId}/publish`, { method: "POST", body: { reviewer: reviewer() } }));
}

export async function addGoldenExample(cardId: number, example: Json) {
  return attempt(() =>
    core(`/admin/cards/${cardId}/golden-examples`, {
      method: "POST",
      body: { ...(example as object), created_by: reviewer() },
    }),
  );
}

export async function deleteGoldenExample(id: number) {
  return attempt(() => core(`/admin/golden-examples/${id}`, { method: "DELETE" }));
}

export async function retryJob(jobId: number) {
  return attempt(() => core(`/admin/jobs/${jobId}/retry`, { method: "POST" }));
}

export async function resolveReport(reportId: number, accepted: boolean, note: string) {
  return attempt(() =>
    core(`/admin/reports/${reportId}/resolve`, {
      method: "POST",
      body: { reviewer: reviewer(), outcome: accepted ? "accepted" : "dismissed", note: note || null },
    }),
  );
}

export async function closeTermChange(changeId: number) {
  return attempt(() =>
    core(`/admin/term-changes/${changeId}/close`, { method: "POST", body: { reviewer: reviewer() } }),
  );
}

export async function closeFeedback(id: number) {
  return attempt(() => core(`/admin/feedback/${id}/close`, { method: "POST", body: { reviewer: reviewer() } }));
}

export async function addInvite(email: string, note: string) {
  return attempt(() =>
    core("/admin/invites", { method: "POST", body: { email, invited_by: reviewer(), note: note.trim() || null } }),
  );
}

export async function removeInvite(email: string) {
  return attempt(() => core(`/admin/invites/${encodeURIComponent(email)}`, { method: "DELETE" }));
}
