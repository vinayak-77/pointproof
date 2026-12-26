import { connection } from "next/server";
import { Suspense } from "react";

import { CoreErrorNotice } from "@/components/CoreErrorNotice";
import { AdminFrame, Empty, Loading, SectionTitle } from "@/components/ui";
import { core } from "@/lib/core";
import { formatNumber } from "@/lib/format";
import type { InviteList } from "@/lib/types";

import { InviteForm, InviteRow } from "./Invites";

export default function InvitesPage() {
  return (
    <AdminFrame current="invites">
      <Suspense fallback={<Loading what="invites" />}>
        <Invites />
      </Suspense>
    </AdminFrame>
  );
}

async function Invites() {
  await connection();
  let list: InviteList;
  try {
    list = await core<InviteList>("/admin/invites");
  } catch (e) {
    return (
      <div className="pt-8">
        <CoreErrorNotice error={e} />
      </div>
    );
  }
  return (
    <>
      <section className="py-10" aria-labelledby="hero">
        <p id="hero" className="text-sm text-ink-3">
          People invited to the beta
        </p>
        <p className="mt-1 text-3xl font-medium tracking-tight text-ink tabular-nums">
          {formatNumber(list.invites.length)}
        </p>
        <p className={`mt-1 max-w-prose text-sm ${list.invite_only ? "text-ink-2" : "text-caution"}`}>
          {list.invite_only
            ? "Sign-in is invite-only: only these addresses can get a code or sign in with Google. Removing one ends their session within 15 minutes."
            : "Sign-in is open to anyone on this server (INVITE_ONLY is off). The list takes effect when it is turned on."}
        </p>
      </section>
      <section aria-label="Invite someone" className="pb-8">
        <SectionTitle>Invite someone</SectionTitle>
        <InviteForm />
      </section>
      <section aria-label="Invited">
        <SectionTitle>Invited</SectionTitle>
        {list.invites.length === 0 ? (
          <Empty>No one yet.</Empty>
        ) : (
          <ul>
            {list.invites.map((i) => (
              <InviteRow key={i.email} invite={i} />
            ))}
          </ul>
        )}
      </section>
    </>
  );
}
