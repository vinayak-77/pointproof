import type { Metadata } from "next";
import { cookies } from "next/headers";
import { Suspense } from "react";

import { AppShell } from "@/components/app-shell";
import { CoreError } from "@/lib/core";
import { badge, unreadWords } from "@/lib/notifications";
import { ACCESS_COOKIE, userCore } from "@/lib/session";

export const metadata: Metadata = { robots: { index: false } };

export default function AppLayout({ children }: LayoutProps<"/">) {
  return (
    <AppShell
      unread={
        <Suspense fallback={null}>
          <UnreadCount />
        </Suspense>
      }
    >
      {children}
    </AppShell>
  );
}

/** The unread count beside "Notifications" (F8). Shows nothing rather than break the page if core is down. */
async function UnreadCount() {
  if (!(await cookies()).get(ACCESS_COOKIE)) return null;
  let unread = 0;
  try {
    unread = (await userCore<{ unread: number }>("/api/v1/me/notifications/unread-count", {}, "/notifications")).unread;
  } catch (e) {
    if (!(e instanceof CoreError)) throw e;
  }
  if (unread <= 0) return null;
  return (
    <>
      <span aria-hidden="true" className="ml-1 text-accent tabular-nums">
        {badge(unread)}
      </span>
      <span className="sr-only">, {unreadWords(unread)}</span>
    </>
  );
}
