"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useMemo, useRef, useState, useTransition } from "react";

import { decideItem, publishDraft, rejectDraft, saveRules } from "@/app/admin/actions";
import { Notice, SectionTitle, StatusText, button, input, label } from "@/components/ui";
import type { ActionResult } from "@/lib/core";
import { formatDate, formatNumber } from "@/lib/format";
import { highlight } from "@/lib/highlight";
import { describeRules } from "@/lib/rules";
import type { DraftDetail, GoldenFailure, Json, ReviewItem } from "@/lib/types";

const ISSUE_TEXT: Record<ReviewItem["issue"], string> = {
  new_rule: "New rule: check it against the quote",
  changed: "Changed since the last version",
  quote_mismatch: "Quote not found in the document",
  missing_quote: "No quote supports this rule",
  low_confidence: "Looks unusual",
};

function Failure({ result }: { result: ActionResult | null }) {
  if (!result || result.ok) return null;
  const failures = (result.data?.failures ?? []) as unknown as GoldenFailure[];
  return (
    <Notice tone="loss" title={result.error}>
      {result.details.length ? <p>{result.details.join("; ")}</p> : null}
      {failures.length ? (
        <ul className="mt-2 space-y-2">
          {failures.map((f) => (
            <li key={f.name}>
              <span className="text-ink">{f.name}</span>: expected{" "}
              <span className="tabular-nums">{formatNumber(f.expected)}</span>, engine gave{" "}
              <span className="tabular-nums">{formatNumber(f.actual)}</span>
              {f.explanation.length ? <span className="block text-ink-3">{f.explanation.join(" ")}</span> : null}
            </li>
          ))}
        </ul>
      ) : null}
    </Notice>
  );
}

export function DraftReview({ draft }: { draft: DraftDetail }) {
  const router = useRouter();
  const [pending, start] = useTransition();
  const [result, setResult] = useState<ActionResult | null>(null);
  const [tab, setTab] = useState<"rules" | "json">("rules");
  const rows = useMemo(() => describeRules(draft.rules as { [k: string]: Json }), [draft.rules]);
  const [selected, setSelected] = useState<string | null>(rows[0]?.key ?? null);
  const [docId, setDocId] = useState<number | null>(draft.documents[0]?.id ?? null);

  const open = draft.items.filter((i) => i.status === "open");
  const editable = draft.status === "in_review";

  // Picking a rule shows the document its first quote comes from.
  function select(key: string) {
    setSelected(key);
    const source = draft.sources.find((s) => s.rule_key === key && s.source_document_id !== null);
    if (source) setDocId(source.source_document_id);
  }

  function run(fn: () => Promise<ActionResult>) {
    start(async () => {
      const r = await fn();
      setResult(r);
      router.refresh();
    });
  }

  return (
    <>
      <section className="flex flex-wrap items-end justify-between gap-6 py-10">
        <div>
          <p className="text-xs tracking-widest text-ink-3 uppercase">{draft.card.issuer}</p>
          <h1 className="mt-1 font-serif text-2xl text-ink">
            <Link href={`/admin/cards/${draft.card.id}`} className="hover:underline">
              {draft.card.name}
            </Link>
            <span className="ml-3 font-sans text-base text-ink-3">draft version {draft.version}</span>
          </h1>
          <p className="mt-2 text-sm text-ink-2">
            <StatusText status={draft.status} />
            {draft.model ? (
              <span className="ml-3 text-ink-3">
                read by {draft.model}, prompt {draft.prompt_version}
              </span>
            ) : null}
          </p>
        </div>
        <div className="sm:text-right">
          <p className="text-3xl font-medium tracking-tight text-ink tabular-nums">{formatNumber(open.length)}</p>
          <p className="text-sm text-ink-3">open of {formatNumber(draft.items.length)} checks</p>
        </div>
      </section>

      {draft.validation_errors?.length ? (
        <div className="mb-8">
          <Notice tone="loss" title="The extracted rules do not match the schema, so this draft cannot be published">
            <ul className="list-disc pl-5 font-mono text-xs">
              {draft.validation_errors.map((e) => (
                <li key={e}>{e}</li>
              ))}
            </ul>
          </Notice>
        </div>
      ) : null}

      <div role="tablist" aria-label="Draft view" className="flex gap-6 border-b border-rule">
        {(["rules", "json"] as const).map((t) => (
          <button
            key={t}
            role="tab"
            type="button"
            aria-selected={tab === t}
            onClick={() => setTab(t)}
            className={`-mb-px min-h-11 border-b-2 text-sm ${tab === t ? "border-ink text-ink" : "border-transparent text-ink-3 hover:text-ink"}`}
          >
            {t === "rules" ? "Rules and quotes" : "Edit JSON"}
          </button>
        ))}
      </div>

      {tab === "rules" ? (
        <div className="mt-6 grid gap-10 lg:grid-cols-[minmax(0,5fr)_minmax(0,6fr)]">
          <RuleList
            draft={draft}
            rows={rows}
            selected={selected}
            onSelect={select}
            disabled={pending || !editable}
            onDecide={(item, approve, note) => run(() => decideItem(item.id, approve, note))}
          />
          <DocumentPane draft={draft} docId={docId} onDoc={setDocId} selected={selected} />
        </div>
      ) : (
        <JsonEditor
          draft={draft}
          disabled={pending || !editable}
          onSave={(rules, note) => run(() => saveRules(draft.id, rules, note))}
        />
      )}

      <Extras draft={draft} />

      <section className="mt-12 border-t border-rule pt-6" aria-label="Publish">
        <Failure result={result} />
        <div className="mt-4 flex flex-wrap items-center gap-4">
          <button
            type="button"
            className={button.primary}
            disabled={pending || !editable || open.length > 0}
            onClick={() => run(() => publishDraft(draft.id))}
          >
            Publish version {draft.version}
          </button>
          <button
            type="button"
            className={button.danger}
            disabled={pending || !editable}
            onClick={() => run(() => rejectDraft(draft.id, "Rejected in review"))}
          >
            Reject draft
          </button>
          <p className="text-sm text-ink-3">
            {open.length > 0
              ? `Approve or reject all ${formatNumber(open.length)} open checks first. Golden examples run on publish.`
              : "All checks decided. Publishing runs the golden examples first."}
          </p>
        </div>
      </section>
    </>
  );
}

function RuleList({
  draft,
  rows,
  selected,
  onSelect,
  disabled,
  onDecide,
}: {
  draft: DraftDetail;
  rows: ReturnType<typeof describeRules>;
  selected: string | null;
  onSelect: (key: string) => void;
  disabled: boolean;
  onDecide: (item: ReviewItem, approve: boolean, note: string) => void;
}) {
  return (
    <section aria-label="Rules">
      <ul>
        {rows.map((row) => {
          const items = draft.items.filter((i) => i.rule_key === row.key);
          const quotes = draft.sources.filter((s) => s.rule_key === row.key);
          const active = selected === row.key;
          return (
            <li key={row.key} className={`border-b border-rule ${active ? "bg-accent-soft" : ""}`}>
              <button
                type="button"
                onClick={() => onSelect(row.key)}
                aria-pressed={active}
                className="block min-h-11 w-full px-2 py-3 text-left"
              >
                <span className="flex items-baseline justify-between gap-3">
                  <span className="font-mono text-xs text-ink-3">{row.key}</span>
                  <span className="text-xs text-ink-3">{row.block}</span>
                </span>
                <span className="mt-1 block text-ink">{row.summary}</span>
              </button>
              {active ? (
                <div className="space-y-3 px-2 pb-4">
                  {quotes.map((q) => (
                    <blockquote key={q.id} className="border-l-2 border-rule pl-3 font-serif text-sm text-ink-2 italic">
                      &ldquo;{q.quote}&rdquo;
                      {q.char_start === null ? (
                        <span className="mt-1 block font-sans text-xs text-caution not-italic">
                          Quote not found in the document
                        </span>
                      ) : null}
                    </blockquote>
                  ))}
                  {items.map((item) => (
                    <ItemRow key={item.id} item={item} disabled={disabled} onDecide={onDecide} />
                  ))}
                </div>
              ) : (
                <p className="px-2 pb-3 text-xs text-ink-3">
                  {items.filter((i) => i.status === "open").length > 0 ? (
                    <span className="text-caution">{items.filter((i) => i.status === "open").length} open</span>
                  ) : (
                    "decided"
                  )}
                </p>
              )}
            </li>
          );
        })}
      </ul>
    </section>
  );
}

function ItemRow({
  item,
  disabled,
  onDecide,
}: {
  item: ReviewItem;
  disabled: boolean;
  onDecide: (item: ReviewItem, approve: boolean, note: string) => void;
}) {
  const [note, setNote] = useState("");
  const warn = item.issue === "quote_mismatch" || item.issue === "missing_quote" || item.issue === "low_confidence";
  return (
    <div className="border-t border-rule pt-3">
      <p className={`text-sm ${warn ? "text-caution" : "text-ink-2"}`}>{ISSUE_TEXT[item.issue]}</p>
      {item.detail && item.issue !== "quote_mismatch" && item.issue !== "missing_quote" ? (
        <p className="mt-1 text-sm text-ink-3">{item.detail}</p>
      ) : null}
      {item.status === "open" ? (
        <div className="mt-2 flex flex-wrap items-center gap-2">
          <label className="sr-only" htmlFor={`note-${item.id}`}>
            Note for check {item.id}
          </label>
          <input
            id={`note-${item.id}`}
            value={note}
            onChange={(e) => setNote(e.target.value)}
            placeholder="Note (optional)"
            className={`${input} max-w-56 text-sm`}
          />
          <button type="button" className={button.secondary} disabled={disabled} onClick={() => onDecide(item, true, note)}>
            Approve
          </button>
          <button type="button" className={button.quiet} disabled={disabled} onClick={() => onDecide(item, false, note)}>
            Reject
          </button>
        </div>
      ) : (
        <p className="mt-1 text-sm">
          <StatusText status={item.status} />
          {item.reviewer ? <span className="ml-2 text-ink-3">by {item.reviewer}</span> : null}
        </p>
      )}
    </div>
  );
}

function DocumentPane({
  draft,
  docId,
  onDoc,
  selected,
}: {
  draft: DraftDetail;
  docId: number | null;
  onDoc: (id: number) => void;
  selected: string | null;
}) {
  const doc = draft.documents.find((d) => d.id === docId) ?? draft.documents[0];
  const mark = useRef<HTMLElement | null>(null);
  const spans = draft.sources
    .filter((s) => s.rule_key === selected && s.source_document_id === doc?.id && s.char_start !== null && s.char_end !== null)
    .map((s) => ({ start: s.char_start as number, end: s.char_end as number, id: String(s.id) }));
  const text = doc?.normalised_text ?? "";
  const segments = highlight(text, spans);
  const firstMarked = segments.findIndex((s) => s.marked);

  useEffect(() => {
    mark.current?.scrollIntoView({ block: "center", behavior: "smooth" });
  }, [selected, doc?.id]);

  if (!doc) {
    return <p className="text-sm text-ink-2">No documents were read for this draft.</p>;
  }
  return (
    <section aria-label="Source document" className="lg:sticky lg:top-4 lg:self-start">
      {draft.documents.length > 1 ? (
        <div className="mb-3">
          <label htmlFor="doc" className={label}>
            Document
          </label>
          <select id="doc" value={doc.id} onChange={(e) => onDoc(Number(e.target.value))} className={`${input} mt-1 text-sm`}>
            {draft.documents.map((d) => (
              <option key={d.id} value={d.id}>
                {d.url}
              </option>
            ))}
          </select>
        </div>
      ) : null}
      <p className="text-sm text-ink-3">
        <span className="break-all">{doc.url}</span>, as read on {formatDate(doc.fetched_at)}
      </p>
      <div
        className="mt-3 max-h-[70vh] overflow-y-auto rounded-sheet border border-rule bg-surface p-4 font-serif text-sm leading-relaxed whitespace-pre-wrap text-ink-2"
        tabIndex={0}
        aria-label="Document text"
      >
        {text === ""
          ? "This document has no text."
          : segments.map((s, i) =>
              s.marked ? (
                <mark
                  key={i}
                  ref={i === firstMarked ? (el) => void (mark.current = el) : undefined}
                  data-testid="quote-mark"
                  className="bg-accent-soft text-ink"
                >
                  {s.text}
                </mark>
              ) : (
                <span key={i}>{s.text}</span>
              ),
            )}
      </div>
    </section>
  );
}

function JsonEditor({
  draft,
  disabled,
  onSave,
}: {
  draft: DraftDetail;
  disabled: boolean;
  onSave: (rules: Json, note: string) => void;
}) {
  const [text, setText] = useState(() => JSON.stringify(draft.rules, null, 2));
  const [note, setNote] = useState("");
  const [parseError, setParseError] = useState<string | null>(null);
  return (
    <section className="mt-6" aria-label="Edit rules JSON">
      <p className="text-sm text-ink-2">
        Fix a value the model got wrong. Saving validates against the schema and reopens checks for every rule you
        changed.
      </p>
      <label htmlFor="rules-json" className="sr-only">
        Rules JSON
      </label>
      <textarea
        id="rules-json"
        value={text}
        onChange={(e) => setText(e.target.value)}
        spellCheck={false}
        rows={24}
        className={`${input} mt-3 py-3 font-mono text-sm`}
      />
      <div className="mt-3 grid gap-3 sm:grid-cols-[1fr_auto]">
        <div>
          <label htmlFor="edit-note" className={label}>
            Why you changed it
          </label>
          <input id="edit-note" value={note} onChange={(e) => setNote(e.target.value)} required className={`${input} mt-1`} />
        </div>
        <div className="flex items-end">
          <button
            type="button"
            className={button.secondary}
            disabled={disabled || note.trim() === ""}
            onClick={() => {
              try {
                const parsed = JSON.parse(text) as Json;
                setParseError(null);
                onSave(parsed, note.trim());
              } catch (e) {
                setParseError((e as Error).message);
              }
            }}
          >
            Save rules
          </button>
        </div>
      </div>
      {parseError ? (
        <div className="mt-3">
          <Notice tone="loss" title="That is not valid JSON">
            <p className="font-mono text-xs">{parseError}</p>
          </Notice>
        </div>
      ) : null}
    </section>
  );
}

function Extras({ draft }: { draft: DraftDetail }) {
  const notModelled = Array.isArray((draft.rules as { not_modelled?: Json }).not_modelled)
    ? ((draft.rules as { not_modelled: { key: string; reason: string }[] }).not_modelled ?? [])
    : [];
  const notStated = draft.not_stated ?? [];
  if (notModelled.length === 0 && notStated.length === 0) return null;
  return (
    <div className="mt-12 grid gap-10 lg:grid-cols-2">
      {notModelled.length ? (
        <section aria-label="Not calculated">
          <SectionTitle>Shown to users, never calculated</SectionTitle>
          <ul>
            {notModelled.map((n) => (
              <li key={n.key} className="border-b border-rule py-3 text-sm text-ink-2">
                <span className="font-mono text-xs text-ink-3">{n.key}</span>
                <span className="mt-1 block">{n.reason}</span>
              </li>
            ))}
          </ul>
        </section>
      ) : null}
      {notStated.length ? (
        <section aria-label="Not stated">
          <SectionTitle>The terms do not say</SectionTitle>
          <ul>
            {notStated.map((n) => (
              <li key={n.topic} className="border-b border-rule py-3 text-sm text-ink-2">
                <span className="text-ink">{n.topic.replaceAll("_", " ")}</span>
                <span className="mt-1 block">{n.note}</span>
              </li>
            ))}
          </ul>
        </section>
      ) : null}
    </div>
  );
}
