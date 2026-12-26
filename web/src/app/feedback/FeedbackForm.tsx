"use client";

import { useState, useTransition } from "react";

import { button, input, label } from "@/components/ui";

import { sendFeedback } from "./actions";

export function FeedbackForm({ from }: { from: string }) {
  const [pending, start] = useTransition();
  const [message, setMessage] = useState("");
  const [sent, setSent] = useState(false);
  const [error, setError] = useState<string | null>(null);

  if (sent) {
    return (
      <p role="status" className="text-base text-ink">
        Thank you. Your message has been sent.
      </p>
    );
  }
  return (
    <form
      onSubmit={(e) => {
        e.preventDefault();
        setError(null);
        start(async () => {
          const result = await sendFeedback(from, message);
          if (result.ok) setSent(true);
          else setError(result.error);
        });
      }}
      className="max-w-prose"
    >
      <label htmlFor="message" className={label}>
        What should we fix or add?
      </label>
      <textarea
        id="message"
        rows={6}
        maxLength={2000}
        value={message}
        onChange={(e) => setMessage(e.target.value)}
        className={`${input} mt-2 py-2`}
      />
      <p className="mt-1 text-xs text-ink-3">Please leave out card numbers and other private details.</p>
      <div className="mt-4 flex flex-wrap items-center gap-3">
        <button type="submit" className={button.primary} disabled={pending}>
          Send feedback
        </button>
        {error ? (
          <p role="alert" className="text-sm text-loss">
            {error}
          </p>
        ) : null}
      </div>
    </form>
  );
}
