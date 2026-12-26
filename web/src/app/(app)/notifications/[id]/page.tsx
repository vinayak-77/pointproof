import Link from "next/link";
import { notFound } from "next/navigation";
import { connection } from "next/server";
import { Suspense } from "react";

import { CoreErrorNotice } from "@/components/CoreErrorNotice";
import { Loading, button } from "@/components/ui";
import { CoreError } from "@/lib/core";
import { formatDateTime } from "@/lib/format";
import { typeWords } from "@/lib/notifications";
import { userCore } from "@/lib/session";
import type { NotificationItem } from "@/lib/types";

import { MarkRead } from "./MarkRead";

export const metadata = { title: "Notification · PointProof" };

export default function NotificationPage({ params }: { params: Promise<{ id: string }> }) {
  return (
    <Suspense fallback={<Loading what="this notification" />}>
      <Detail params={params} />
    </Suspense>
  );
}

async function Detail({ params }: { params: Promise<{ id: string }> }) {
  await connection();
  const { id } = await params;
  if (!/^\d{1,18}$/.test(id)) notFound();
  let n: NotificationItem;
  try {
    n = await userCore<NotificationItem>(`/api/v1/me/notifications/${id}`, {}, `/notifications/${id}`);
  } catch (e) {
    if (e instanceof CoreError && e.status === 404) notFound();
    return (
      <div className="pt-8">
        <CoreErrorNotice error={e} />
      </div>
    );
  }
  return (
    <article className="pt-10" aria-labelledby="n-title">
      <Link href="/notifications" className={`${button.quiet} -ml-3`}>
        All notifications
      </Link>
      <p className="mt-4 text-sm text-ink-3">
        {typeWords(n.type)} · {formatDateTime(n.created_at)}
      </p>
      <h1 id="n-title" className="mt-1 font-serif text-xl text-ink">
        {n.title}
      </h1>
      <p className="mt-4 max-w-prose text-base text-ink-2">{n.body}</p>
      {n.link ? (
        <Link href={n.link} className={`${button.primary} mt-6`}>
          Open
        </Link>
      ) : null}
      {n.read_at ? null : <MarkRead id={n.id} />}
    </article>
  );
}
