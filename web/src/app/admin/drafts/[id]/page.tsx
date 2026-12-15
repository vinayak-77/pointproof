import { notFound } from "next/navigation";
import { connection } from "next/server";
import { Suspense } from "react";

import { CoreErrorNotice } from "@/components/CoreErrorNotice";
import { AdminFrame, Loading } from "@/components/ui";
import { CoreError, core } from "@/lib/core";
import type { DraftDetail } from "@/lib/types";

import { DraftReview } from "./DraftReview";

export default function DraftPage({ params }: { params: Promise<{ id: string }> }) {
  return (
    <AdminFrame current="cards">
      <Suspense fallback={<Loading what="the draft" />}>
        <Draft params={params} />
      </Suspense>
    </AdminFrame>
  );
}

async function Draft({ params }: { params: Promise<{ id: string }> }) {
  await connection();
  const { id } = await params;
  const draftId = Number(id);
  if (!Number.isInteger(draftId)) notFound();
  let draft: DraftDetail;
  try {
    draft = await core<DraftDetail>(`/admin/review/drafts/${draftId}`);
  } catch (e) {
    if (e instanceof CoreError && e.status === 404) notFound();
    return (
      <div className="pt-8">
        <CoreErrorNotice error={e} />
      </div>
    );
  }
  return <DraftReview draft={draft} />;
}
