"use client";

import { useState, useTransition } from "react";

import { button } from "@/components/ui";

import { deleteAccount } from "./actions";

export function DeleteAccount() {
  const [confirming, setConfirming] = useState(false);
  const [pending, start] = useTransition();
  if (!confirming) {
    return (
      <button type="button" className={`${button.danger} mt-4`} onClick={() => setConfirming(true)}>
        Delete my account
      </button>
    );
  }
  return (
    <div className="mt-4 flex flex-wrap items-center gap-2" role="group" aria-label="Confirm deletion">
      <button type="button" className={button.danger} disabled={pending} onClick={() => start(() => deleteAccount())}>
        {pending ? "Deleting…" : "Yes, delete everything"}
      </button>
      <button type="button" className={button.quiet} onClick={() => setConfirming(false)}>
        Keep my account
      </button>
    </div>
  );
}
