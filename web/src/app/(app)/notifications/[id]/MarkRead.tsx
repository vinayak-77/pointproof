"use client";

import { useEffect } from "react";

import { markRead } from "../actions";

/** Marks the notification read once it has been opened in the browser (not on a prefetch or a server render). */
export function MarkRead({ id }: { id: number }) {
  useEffect(() => {
    void markRead(id);
  }, [id]);
  return null;
}
