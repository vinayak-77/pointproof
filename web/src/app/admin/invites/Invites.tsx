"use client";

import { useRouter } from "next/navigation";
import { useState, useTransition } from "react";

import { button, input, label } from "@/components/ui";
import { formatDate } from "@/lib/format";
import type { Invite } from "@/lib/types";

import { addInvite, removeInvite } from "../actions";

export function InviteForm() {
  const router = useRouter();
  const [pending, start] = useTransition();
  const [email, setEmail] = useState("");
  const [note, setNote] = useState("");
  const [error, setError] = useState<string | null>(null);
  return (
    <form
      className="grid max-w-xl gap-3 pt-4 sm:grid-cols-[1fr_1fr_auto] sm:items-end"
      onSubmit={(e) => {
        e.preventDefault();
        setError(null);
        start(async () => {
          const r = await addInvite(email, note);
          if (r.ok) {
            setEmail("");
            setNote("");
            router.refresh();
          } else setError(r.error);
        });
      }}
    >
      <div>
        <label htmlFor="invite-email" className={label}>
          Email
        </label>
        <input
          id="invite-email"
          type="email"
          required
          value={email}
          onChange={(e) => setEmail(e.target.value)}
          className={`${input} mt-1`}
        />
      </div>
      <div>
        <label htmlFor="invite-note" className={label}>
          Note, optional
        </label>
        <input id="invite-note" maxLength={200} value={note} onChange={(e) => setNote(e.target.value)} className={`${input} mt-1`} />
      </div>
      <button type="submit" className={button.primary} disabled={pending}>
        Invite
      </button>
      {error ? (
        <p role="alert" className="text-sm text-loss sm:col-span-3">
          {error}
        </p>
      ) : null}
    </form>
  );
}

export function InviteRow({ invite }: { invite: Invite }) {
  const router = useRouter();
  const [pending, start] = useTransition();
  const [error, setError] = useState<string | null>(null);
  return (
    <li className="flex flex-wrap items-center justify-between gap-x-4 gap-y-1 border-b border-rule py-3">
      <div>
        <p className="text-base text-ink">{invite.email}</p>
        <p className="text-sm text-ink-3">
          Invited {formatDate(invite.created_at)} by {invite.invited_by}
          {invite.note ? `. ${invite.note}` : ""}
        </p>
      </div>
      <div className="flex items-center gap-2">
        <button
          type="button"
          className={button.quiet}
          disabled={pending}
          aria-label={`Remove ${invite.email}`}
          onClick={() =>
            start(async () => {
              const r = await removeInvite(invite.email);
              if (r.ok) router.refresh();
              else setError(r.error);
            })
          }
        >
          Remove
        </button>
        {error ? (
          <p role="alert" className="text-sm text-loss">
            {error}
          </p>
        ) : null}
      </div>
    </li>
  );
}
