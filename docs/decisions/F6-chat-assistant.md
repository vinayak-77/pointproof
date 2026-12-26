# F6 Chat assistant: decisions

Written 2026-12-20, stacked on R1 (PR #24). Covers F6-S1 to F6-S5. Every model call is mocked (`LLM_MODE=mock`,
recorded turns in `ai-service/fixtures/llm/chat/`), so nothing here has cost money. Every decision was made by Claude
and is open for Vinayak's review.

## Open assumptions (answer these first)

1. **The chat lives at `/ask/chat`, linked from the Ask form (D1).** The form stays the Ask tab's first screen because
   it works with no model at all; say if you want the chat to be the first screen instead.
2. **Answers are sent whole, after the check, not word by word (D2).** The user sees status lines ("Working out what
   each card earns") while tools run, then the checked answer. The roadmap's "first token in 2 seconds" becomes
   "first status line in 2 seconds"; a full answer is expected in 3 to 6 seconds on Claude Haiku 5.5.
3. **Terms search is Postgres full-text only, no vectors yet (D3).** Fine for 5 to 30 cards; revisit if questions
   phrased unlike the bank's wording are missed in the beta.
4. **Quota 30 questions a user a day (UTC day), budget steps at 70% and 90% of the same $10 monthly cap (D7).**
5. **The chat eval has 12 real questions, not 100 (D9).** 100 needs real published cards; until then the free
   grounding eval (25 labelled replies) is the CI gate.
6. **Nothing was tried with the real model.** A first live run of the 12 questions costs about one cent; it is your
   call when to switch `LLM_MODE=live`.

## Conventions followed

- The model never produces a reward number: every figure comes from a core-api tool backed by the engine.
- The user id in every tool call comes from core-api's request, never from the model.
- User text is masked (`statements/masking.py`) before it reaches the model; bank text only appears in tool results.

### D1. Chat at /ask/chat; the best-card form stays at /ask

- **Area:** frontend
- **Decision:** a new page `/ask/chat` ("Ask in your own words"), linked from the form's intro; the chat links back.
  When the budget switches chat off, the chat page shows a notice pointing to the form.
- **Why:** the form needs no model and always works; the budget guard (S4) must be able to fall back to it, and the
  F5 tests and screenshots stay valid.
- **Alternatives considered:**
  1. Replace the form with the chat at `/ask`. Not chosen: at 90% of the budget the tab would have nothing to show
     but a link, and F5's tested flow would move.
  2. Tabs inside `/ask`. Not chosen: two very different screens in one route, more client state, no gain for a phone.
- **Revisit if:** beta users mostly use the chat; then make it the first screen and keep the form one tap away.

### D2. Stream status events, send the answer only after the grounding check

- **Area:** AI, backend
- **Decision:** the AI service sends SSE events `status` (one per tool call, and "Checking the figures" on a
  regeneration), then one `answer` with text, citations and outcome, then `done`. Core-api relays the bytes; the web
  route relays them again.
- **Why:** the check needs the whole reply. Streaming tokens first would show unchecked numbers and then take them back.
- **Alternatives considered:**
  1. Stream tokens and retract on a failed check. Not chosen: the user may have read and acted on a wrong figure.
  2. No streaming, one JSON response. Not chosen: a 4-round turn can take several seconds with no sign of progress.
- **Revisit if:** latency in the beta is poor; then stream a checked answer sentence by sentence.

### D3. Terms search with Postgres full-text search on passages, no embeddings yet

- **Area:** database, AI
- **Decision:** `term_chunk` rows (about 700 characters, whole paragraphs, section from the heading) are written when a
  document's normalised text is saved, replacing older passages from the same source. `search_terms` ORs the
  question's words into a `tsquery` and ranks with `ts_rank`, top 4.
- **Why:** free, no model download, exact bank wording is what users search for (fee, lounge, waiver), and it is a
  few dozen documents.
- **Alternatives considered:**
  1. fastembed embeddings in pgvector plus full-text (the roadmap plan). Not chosen yet: the model download is a new
     dependency to host and pin, and with so few passages it adds little; the column can be added later.
  2. The model reads the whole document each time. Not chosen: cost per question, and passages give citable ids.
- **Revisit if:** the eval or beta shows questions missed because of different wording.

### D4. Citation markers resolved by code; the app draws the source

- **Area:** AI, frontend
- **Decision:** the model writes `[ref:<card slug>/<rule key>]` or `[ref:terms/<id>]`. Code keeps only keys found in
  this turn's tool results, swaps them for `[1]`, `[2]` and sends the stored quote, URL and date. An unknown key fails
  the check like a wrong number.
- **Why:** the model can never write a link or a quote of its own.
- **Alternatives considered:**
  1. Let the model write the quote. Not chosen: it can paraphrase or invent.
  2. Cite every source of every tool result under the answer. Not chosen: noise; the reader cannot tell which sentence
     relies on which rule.
- **Revisit if:** models start citing reliably without markers in structured output (then use a citations field).

### D5. History is the last 6 turns plus a list of older questions, not a model-written summary

- **Area:** backend, AI
- **Decision:** core-api sends the last 12 messages and, when there are older ones, "Earlier in this chat the user
  asked: q1 | q2 ..." (up to 5, cut at 120 characters).
- **Why:** a summary written by the model costs a call per turn and could carry a wrong figure forward.
- **Alternatives considered:**
  1. A model summary (the roadmap plan). Not chosen: cost and the grounding risk above.
  2. Send the whole conversation. Not chosen: tokens grow with every turn.
- **Revisit if:** follow-ups in long chats lose context in the beta.

### D6. One regeneration, then a templated answer; limits end the turn the same way

- **Area:** AI
- **Decision:** a failed check gets one more call with the reason ("the numbers 85"). A second failure, more than 4
  tool rounds, more than 6,000 output tokens or a non-end stop gives a template built from the latest best-card or
  single-card result ("Demo Bank Gold: ₹80.00 [1]."), marked in the app "Built straight from PointProof's figures".
  With no such result it says it cannot answer with checkable figures. Outcomes are stored: grounded, regenerated,
  template, limited, declined, error.
- **Why:** the roadmap's rule, plus a visible marker so the beta shows how often the model fails.
- **Alternatives considered:**
  1. Retry until it passes. Not chosen: unbounded cost.
  2. Show the failed answer with a warning. Not chosen: breaks the one rule.

### D7. Budget guard in core-api from the llm_call sum; quota in Redis

- **Area:** backend
- **Decision:** `ChatBudget` reads this UTC month's spend from `llm_call` (same sum as the AI service's monthly stop)
  against `LLM_MONTHLY_CAP_USD`: below 70% open, from 70% invited testers only, from 90% "form" mode (503 with
  `data.mode = form`). The daily quota uses the R1 `FixedWindowLimiter` with a new read-only `used()`.
- **Why:** core-api is where a question enters, so it can refuse before any cost; one source of truth for spend.
- **Alternatives considered:**
  1. A Redis spend counter (the design doc). Not chosen: a second number that can drift from `llm_call` (R1 D3).
  2. Let the AI service decide. Not chosen: the question would already be stored and the stream open.

### D8. Core-api relays the AI service's stream; the AI service stores the answer itself

- **Area:** backend
- **Decision:** `POST /api/v1/me/chat` checks, stores the question and returns a `StreamingResponseBody` that copies the
  AI service's events. The AI service posts the checked answer to `/internal/chat/answers` before sending it. If the AI
  service is unreachable or errors before an answer, core-api sends and stores an apology. Core-api calls the AI
  service with the existing service token.
- **Why:** the browser only ever talks to the web app and core-api (one auth path); the answer is stored even if the
  browser disconnects.
- **Alternatives considered:**
  1. The web app calls the AI service directly. Not chosen: a second public service and auth path.
  2. Core-api parses the stream and stores the answer. Not chosen: it would have to understand every event; the AI
     service already has the final answer as data.

### D9. Two chat evals: a free grounding set in CI, and a question set run on demand

- **Area:** AI
- **Decision:** `evals/chat/grounding.jsonl` (25 labelled replies, gate: all 14 bad ones caught, no false alarm) runs
  in `pytest`. `evals/chat/questions.jsonl` (12 Demo Bank questions) runs through a live stack with
  `--questions --user-id`, live mode only with `--spend`.
- **Why:** the check is the safety net and can be tested for free; question quality needs the real model.
- **Alternatives considered:**
  1. 100 questions now. Not chosen: only fictional Demo Bank cards exist, so they would test the recordings.
  2. No eval until live. Not chosen: the grounding check is the part that must never regress.
