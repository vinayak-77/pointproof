import Link from "next/link";
import { connection } from "next/server";
import { Suspense } from "react";

import { CoreErrorNotice } from "@/components/CoreErrorNotice";
import { Loading } from "@/components/ui";
import { formatDate } from "@/lib/format";
import { userCore } from "@/lib/session";
import type { ChatConversation, ChatStatus, ChatThread } from "@/lib/types";

import { Chat } from "./Chat";

export const metadata = { title: "Ask in your own words · PointProof" };

type Search = Promise<{ c?: string | string[] }>;

export default function ChatPage({ searchParams }: { searchParams: Search }) {
  return (
    <Suspense fallback={<Loading what="the chat" />}>
      <ChatScreen searchParams={searchParams} />
    </Suspense>
  );
}

async function ChatScreen({ searchParams }: { searchParams: Search }) {
  await connection();
  const raw = (await searchParams).c;
  const id = Number(Array.isArray(raw) ? raw[0] : raw);
  const next = Number.isInteger(id) && id > 0 ? `/ask/chat?c=${id}` : "/ask/chat";
  let status: ChatStatus;
  let thread: ChatThread | null = null;
  let past: ChatConversation[] = [];
  try {
    status = await userCore<ChatStatus>("/api/v1/me/chat/status", {}, next);
    if (Number.isInteger(id) && id > 0) {
      thread = await userCore<ChatThread>(`/api/v1/me/chats/${id}`, {}, next);
    } else {
      past = await userCore<ChatConversation[]>("/api/v1/me/chats", {}, next);
    }
  } catch (e) {
    return (
      <div className="pt-8">
        <CoreErrorNotice error={e} />
      </div>
    );
  }

  return (
    <section className="pt-10" aria-labelledby="chat-title">
      <div className="flex items-baseline justify-between gap-4">
        <h1 id="chat-title" className="font-serif text-xl text-ink">
          Ask in your own words
        </h1>
        {thread ? (
          <Link href="/ask/chat" className="inline-flex min-h-11 shrink-0 items-center text-sm whitespace-nowrap text-ink-2 underline-offset-4 hover:text-ink hover:underline">
            New chat
          </Link>
        ) : null}
      </div>
      <p className="mt-2 max-w-prose text-sm text-ink-2">
        Every figure comes from PointProof&rsquo;s rewards engine and each bank&rsquo;s own terms. Tap a small raised
        number to read the bank&rsquo;s sentence.{" "}
        <Link href="/ask" className="text-ink underline underline-offset-4">
          Use the form instead
        </Link>
      </p>

      <Chat key={thread?.id ?? "new"} status={status} thread={thread} />

      {!thread && past.length > 0 ? (
        <section aria-labelledby="past-title" className="mt-12">
          <h2 id="past-title" className="border-b border-rule pb-2 font-serif text-lg text-ink">
            Earlier chats
          </h2>
          <ul>
            {past.map((c) => (
              <li key={c.id} className="border-b border-rule">
                <Link href={`/ask/chat?c=${c.id}`} className="flex min-h-11 items-baseline justify-between gap-4 py-3 hover:bg-surface">
                  <span className="text-base text-ink">{c.title}</span>
                  <span className="shrink-0 text-sm text-ink-3 tabular-nums">{formatDate(c.updated_at)}</span>
                </Link>
              </li>
            ))}
          </ul>
        </section>
      ) : null}
    </section>
  );
}
