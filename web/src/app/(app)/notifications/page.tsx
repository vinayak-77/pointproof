import Link from "next/link";
import { connection } from "next/server";
import { Suspense } from "react";

import { CoreErrorNotice } from "@/components/CoreErrorNotice";
import { Loading, button } from "@/components/ui";
import { formatDate } from "@/lib/format";
import { pageParam, typeWords, unreadWords } from "@/lib/notifications";
import { userCore } from "@/lib/session";
import type { NotificationPage } from "@/lib/types";

import { MarkAllRead } from "./MarkAllRead";

export const metadata = { title: "Notifications · PointProof" };

type Search = Promise<{ page?: string | string[] }>;

export default function NotificationsPage({ searchParams }: { searchParams: Search }) {
  return (
    <Suspense fallback={<Loading what="your notifications" />}>
      <Inbox searchParams={searchParams} />
    </Suspense>
  );
}

async function Inbox({ searchParams }: { searchParams: Search }) {
  await connection();
  const page = pageParam((await searchParams).page);
  let data: NotificationPage;
  try {
    data = await userCore<NotificationPage>(`/api/v1/me/notifications?page=${page}`, {}, "/notifications");
  } catch (e) {
    return (
      <div className="pt-8">
        <CoreErrorNotice error={e} />
      </div>
    );
  }

  return (
    <section className="pt-10" aria-labelledby="inbox-title">
      <div className="flex items-end justify-between gap-4 border-b border-rule pb-3">
        <div>
          <h1 id="inbox-title" className="font-serif text-xl text-ink">
            Notifications
          </h1>
          <p className="mt-1 text-sm text-ink-3">{data.unread > 0 ? unreadWords(data.unread) : "All read"}</p>
        </div>
        {data.unread > 0 ? <MarkAllRead /> : null}
      </div>

      {data.items.length === 0 && page === 0 ? (
        <p className="max-w-prose py-8 text-sm text-ink-2">
          Nothing yet. PointProof tells you here when a card&rsquo;s rules change, points are about to expire or a
          milestone is reached.
        </p>
      ) : (
        <ul>
          {data.items.map((n) => (
            <li key={n.id} className="border-b border-rule">
              <Link href={`/notifications/${n.id}`} className="block py-4 hover:bg-surface">
                <span className="flex items-baseline justify-between gap-4 text-sm text-ink-3">
                  <span>
                    {n.read_at ? null : <span className="mr-2 font-medium text-accent">New</span>}
                    {typeWords(n.type)}
                  </span>
                  <span className="shrink-0 tabular-nums">{formatDate(n.created_at)}</span>
                </span>
                <span className={`mt-1 block text-base ${n.read_at ? "text-ink-2" : "font-medium text-ink"}`}>{n.title}</span>
                <span className="mt-1 line-clamp-2 block text-sm text-ink-2">{n.body}</span>
              </Link>
            </li>
          ))}
        </ul>
      )}

      {page > 0 || data.has_more ? (
        <nav aria-label="Pages" className="flex justify-between py-4">
          {page > 0 ? (
            <Link href={page === 1 ? "/notifications" : `/notifications?page=${page - 1}`} className={button.quiet}>
              Newer
            </Link>
          ) : (
            <span />
          )}
          {data.has_more ? (
            <Link href={`/notifications?page=${page + 1}`} className={button.quiet}>
              Older
            </Link>
          ) : null}
        </nav>
      ) : null}
    </section>
  );
}
