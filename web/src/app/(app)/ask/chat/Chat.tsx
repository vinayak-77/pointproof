"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useRef, useState } from "react";

import { Notice, button } from "@/components/ui";
import { outcomeNote, parseSse, remainingWords, segments } from "@/lib/chat";
import { formatDate } from "@/lib/format";
import { hostOf } from "@/lib/proof";
import type { ChatCitation, ChatMessage, ChatOutcome, ChatStatus, ChatThread } from "@/lib/types";

const EXAMPLES = [
  "Which card for dinner at Starbucks, ₹1,500?",
  "What annual fees do my cards charge?",
  "Do my cards give airport lounge access?",
];

type Turn = { question: string; answer: ChatMessage | null; status: string | null };

/** The chat (F6): questions and checked answers as a ledger, citations as numbered marks that open the bank's words. */
export function Chat({ status, thread }: { status: ChatStatus; thread: ChatThread | null }) {
  // Another chat starts afresh. The chat just started here must not: it gets its id while the person is reading the
  // first answer, and starting afresh would close an open source or drop a follow-up already sent.
  const [slot, setSlot] = useState<{ n: number; own: number | null; arrived: boolean }>({ n: 0, own: null, arrived: false });
  if (slot.own !== null) {
    if (thread?.id === slot.own) {
      if (!slot.arrived) setSlot({ ...slot, arrived: true });
    } else if (thread || slot.arrived) {
      setSlot({ n: slot.n + 1, own: null, arrived: false });
    }
  }
  const key = slot.own === null && thread ? `chat-${thread.id}` : `new-${slot.n}`;
  return (
    <Conversation
      key={key}
      status={status}
      thread={thread}
      onStarted={(id) => setSlot((s) => ({ ...s, own: id, arrived: false }))}
    />
  );
}

function Conversation({
  status,
  thread,
  onStarted,
}: {
  status: ChatStatus;
  thread: ChatThread | null;
  onStarted: (id: number) => void;
}) {
  const router = useRouter();
  const [turns, setTurns] = useState<Turn[]>(() => pair(thread?.messages ?? []));
  const [conversation, setConversation] = useState<number | null>(thread?.id ?? null);
  const [remaining, setRemaining] = useState(status.remaining_today);
  const [problem, setProblem] = useState<{ title: string; form: boolean } | null>(null);
  const [busy, setBusy] = useState(false);
  const [draft, setDraft] = useState("");
  const [proof, setProof] = useState<ChatCitation | null>(null);
  const dialog = useRef<HTMLDialogElement>(null);
  const end = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (turns.length === 0) return;
    const reduce = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    end.current?.scrollIntoView({ behavior: reduce ? "auto" : "smooth", block: "end" });
  }, [turns]);

  function open(c: ChatCitation) {
    setProof(c);
    dialog.current?.showModal();
  }

  async function ask(question: string) {
    const text = question.trim();
    if (!text || busy) return;
    setBusy(true);
    setProblem(null);
    setDraft("");
    setTurns((t) => [...t, { question: text, answer: null, status: "Reading your question" }]);
    const update = (fn: (turn: Turn) => Turn) => setTurns((t) => [...t.slice(0, -1), fn(t[t.length - 1])]);
    let answered = false;
    try {
      const response = await fetch("/ask/chat/stream", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ conversation_id: conversation, message: text }),
      });
      const type = response.headers.get("content-type") ?? "";
      if (!response.ok || !type.startsWith("text/event-stream") || !response.body) {
        const body = type.includes("json") ? ((await response.json()) as { error?: string; data?: { mode?: string } }) : {};
        setTurns((t) => t.slice(0, -1));
        setDraft(text);
        if (response.status === 401 || response.redirected) {
          setProblem({ title: "Sign in again to keep asking.", form: false });
        } else {
          setProblem({
            title: sentence(body.error ?? "Something went wrong. Try again."),
            form: response.status === 429 || body.data?.mode === "form",
          });
        }
        if (response.status === 429) setRemaining(0);
        return;
      }
      const reader = response.body.pipeThrough(new TextDecoderStream()).getReader();
      let buffer = "";
      for (;;) {
        const { value, done } = await reader.read();
        if (done) break;
        const parsed = parseSse(buffer + value);
        buffer = parsed.rest;
        for (const e of parsed.events) {
          const data = e.data as Record<string, unknown>;
          if (e.event === "conversation" && typeof data.conversation_id === "number") {
            const id = data.conversation_id;
            if (conversation === null) {
              setConversation(id);
              onStarted(id);
              window.history.replaceState(null, "", `/ask/chat?c=${id}`);
            }
          } else if (e.event === "status" && typeof data.text === "string") {
            const line = data.text;
            update((turn) => ({ ...turn, status: line }));
          } else if (e.event === "answer") {
            answered = true;
            const message: ChatMessage = {
              id: Date.now(),
              role: "assistant",
              text: String(data.text ?? ""),
              citations: (data.citations as ChatCitation[]) ?? [],
              outcome: (data.outcome as ChatOutcome) ?? null,
              created_at: new Date().toISOString(),
            };
            update((turn) => ({ ...turn, answer: message, status: null }));
          }
        }
      }
      setRemaining((r) => Math.max(0, r - 1));
    } catch {
      // The connection dropped: the answer may still be stored; the page shows it after a refresh.
    } finally {
      if (!answered) {
        update((turn) => ({
          ...turn,
          status: null,
          answer: {
            id: Date.now(),
            role: "assistant",
            text: "The answer did not arrive. Refresh the page to see if it was saved, or ask again.",
            citations: [],
            outcome: "error",
            created_at: new Date().toISOString(),
          },
        }));
      }
      setBusy(false);
      router.refresh();
    }
  }

  const closed = status.mode === "form";
  const empty = turns.length === 0;

  return (
    <>
      {closed ? (
        <div className="mt-6">
          <Notice tone="caution" title={status.reason ?? "Chat is paused."}>
            <Link href="/ask" className="text-ink underline underline-offset-4">
              Open the best-card form
            </Link>
          </Notice>
        </div>
      ) : null}

      {empty && !closed ? (
        <div className="mt-8">
          <p className="text-sm text-ink-3">For example</p>
          <ul className="mt-2 border-t border-rule">
            {EXAMPLES.map((q) => (
              <li key={q} className="border-b border-rule">
                <button
                  type="button"
                  onClick={() => ask(q)}
                  disabled={busy || remaining <= 0}
                  className="block min-h-11 w-full py-3 text-left text-base text-ink-2 hover:text-ink disabled:opacity-40"
                >
                  {q}
                </button>
              </li>
            ))}
          </ul>
        </div>
      ) : null}

      {!empty ? (
        <ol className="mt-8 border-t border-rule" aria-label="Conversation" aria-live="polite">
          {turns.map((t, i) => (
            <li key={i} className="border-b border-rule py-6">
              <p className="text-sm text-ink-3">You asked</p>
              <p className="mt-1 text-base text-ink-2">{t.question}</p>
              {t.answer ? (
                <Answer message={t.answer} onCite={open} />
              ) : (
                <p role="status" className="mt-4 text-sm text-ink-3">
                  {t.status ?? "Working"}&hellip;
                </p>
              )}
            </li>
          ))}
        </ol>
      ) : null}
      <div ref={end} />

      {problem ? (
        <div className="mt-6">
          <Notice tone="caution" title={problem.title}>
            {problem.form ? (
              <Link href="/ask" className="text-ink underline underline-offset-4">
                Open the best-card form
              </Link>
            ) : null}
          </Notice>
        </div>
      ) : null}

      {!closed ? (
        <form
          className="mt-8"
          onSubmit={(e) => {
            e.preventDefault();
            ask(draft);
          }}
        >
          <label htmlFor="question" className="block text-sm text-ink-2">
            {empty ? "Your question" : "Ask a follow-up"}
          </label>
          <textarea
            id="question"
            name="question"
            rows={2}
            maxLength={1000}
            value={draft}
            onChange={(e) => setDraft(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === "Enter" && !e.shiftKey) {
                e.preventDefault();
                ask(draft);
              }
            }}
            placeholder="₹40,000 on Amazon in the sale: which card?"
            className="mt-1 block w-full resize-y rounded-control border border-rule bg-surface px-3 py-2 text-base text-ink placeholder:text-ink-3 focus:border-accent"
          />
          <div className="mt-3 flex items-center justify-between gap-4">
            <p className="text-sm text-ink-3 tabular-nums">{remainingWords(remaining)}</p>
            <button type="submit" className={button.primary} disabled={busy || !draft.trim() || remaining <= 0}>
              {busy ? "Asking…" : "Ask"}
            </button>
          </div>
        </form>
      ) : null}

      <dialog
        ref={dialog}
        onClose={() => setProof(null)}
        aria-labelledby="cite-title"
        className="m-0 mt-auto max-h-[85vh] w-full max-w-none overflow-y-auto rounded-t-sheet bg-surface p-0 text-ink shadow-float backdrop:bg-scrim sm:m-auto sm:max-w-lg sm:rounded-sheet"
      >
        {proof ? <Source citation={proof} onClose={() => dialog.current?.close()} /> : null}
      </dialog>
    </>
  );
}

function Answer({ message, onCite }: { message: ChatMessage; onCite: (c: ChatCitation) => void }) {
  const byNumber = new Map(message.citations.map((c) => [c.n, c]));
  const note = outcomeNote(message.outcome);
  return (
    <div className="mt-4">
      <p className="max-w-prose text-base whitespace-pre-line text-ink">
        {segments(message.text, new Set(byNumber.keys())).map((s, i) =>
          s.kind === "text" ? (
            <span key={i}>{s.text}</span>
          ) : (
            <button
              key={i}
              type="button"
              onClick={() => onCite(byNumber.get(s.n)!)}
              aria-haspopup="dialog"
              aria-label={`Source ${s.n}, the bank’s words`}
              className="ml-0.5 px-0.5 align-super text-xs text-ink-2 tabular-nums underline decoration-ink-3 decoration-dotted underline-offset-2 hover:text-ink"
            >
              {s.n}
            </button>
          ),
        )}
      </p>
      {note ? <p className="mt-2 text-sm text-ink-3">{note}</p> : null}
      {message.citations.length > 0 ? (
        <ol className="mt-4 text-sm text-ink-3">
          {message.citations.map((c) => (
            <li key={c.n}>
              <button type="button" onClick={() => onCite(c)} aria-haspopup="dialog" className="min-h-11 text-left hover:text-ink sm:min-h-0 sm:py-1">
                <span className="tabular-nums">{c.n}.</span> {c.card ?? "Card terms"} &middot; {hostOf(c.url)}
                {c.fetched_at ? <>, as read on {formatDate(c.fetched_at)}</> : null}
              </button>
            </li>
          ))}
        </ol>
      ) : null}
    </div>
  );
}

function Source({ citation, onClose }: { citation: ChatCitation; onClose: () => void }) {
  const slug = citation.key.includes("/") && !citation.key.startsWith("terms/") ? citation.key.split("/")[0] : null;
  return (
    <div className="p-6">
      <div className="flex items-start justify-between gap-4">
        <p id="cite-title" className="text-sm text-ink-3">
          {citation.card ?? "Card terms"}
        </p>
        <button type="button" onClick={onClose} className={button.quiet} autoFocus>
          Close
        </button>
      </div>
      <figure className="mt-2">
        <blockquote className="font-serif text-base text-ink italic">&ldquo;{citation.quote}&rdquo;</blockquote>
        <figcaption className="mt-2 text-sm text-ink-3">
          <a href={citation.url} target="_blank" rel="noopener noreferrer" className="text-ink-2 underline underline-offset-4 hover:text-ink">
            {hostOf(citation.url)}
          </a>
          {citation.fetched_at ? <>, as read on {formatDate(citation.fetched_at)}</> : null}.
        </figcaption>
      </figure>
      {slug ? (
        <p className="mt-4 text-sm">
          <Link href={`/cards/${slug}`} className="text-ink-2 underline underline-offset-4 hover:text-ink">
            All rules for this card, and report a problem
          </Link>
        </p>
      ) : null}
    </div>
  );
}

function pair(messages: ChatMessage[]): Turn[] {
  const out: Turn[] = [];
  for (const m of messages) {
    if (m.role === "user") out.push({ question: m.text, answer: null, status: null });
    else if (out.length > 0 && out[out.length - 1].answer === null) out[out.length - 1].answer = m;
  }
  return out;
}

function sentence(s: string): string {
  const t = s.trim();
  if (!t) return t;
  const first = t[0].toUpperCase() + t.slice(1);
  return /[.!?]$/.test(first) ? first : `${first}.`;
}
