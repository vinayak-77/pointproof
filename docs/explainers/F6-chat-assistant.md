# F6 Chat assistant: how it works

Built 2026-12-20, stories F6-S1 to F6-S5, with every model call mocked. Decisions:
[`F6-chat-assistant.md`](../decisions/F6-chat-assistant.md). Challenges:
[`F6-chat-assistant.md`](../challenges/F6-chat-assistant.md). Screenshots: `docs/screenshots/f6/`.

## Bundles

| Bundle | Stories | Question it answers | Where |
| --- | --- | --- | --- |
| A. Entry and limits | S4 | May this person ask now, and with what history? | `core-api/.../chat/ChatService`, `ChatBudget`, `ChatController`, `AiTurnRelay` |
| B. Tools | S1, S3 | Where do the facts come from? | `chat/AgentToolsController`, `chat/TermChunks`, `ai-service/app/chat/tools.py` |
| C. Agent loop | S1 | How does a question become an answer? | `ai-service/app/chat/agent.py`, `api.py`, `prompt.py` |
| D. Grounding check | S2 | How do we know every figure is real? | `ai-service/app/chat/grounding.py` |
| E. Screen and evals | S2, S5 | What does the user see; how is quality measured? | `web/src/app/(app)/ask/chat`, `evals/chat` |

## Big picture

The user types a question at `/ask/chat`. Core-api checks the budget and the daily quota, stores the question and
asks the AI service for a turn. The AI service runs a tool loop with the model; every tool is a core-api endpoint
backed by the rewards engine or the stored terms. When the model answers, code checks every number and citation
against what the tools returned, stores the answer and streams it back.

```mermaid
sequenceDiagram
  participant B as Browser
  participant W as Next route /ask/chat/stream
  participant C as core-api
  participant A as ai-service
  participant M as Model (mock or Claude)
  B->>W: POST question
  W->>C: POST /api/v1/me/chat (access token)
  C->>C: budget level, quota 30/day, store question, last 6 turns
  C->>A: POST /agent/turn (service token)
  loop at most 4 tool rounds
    A->>M: messages + 7 tools
    M-->>A: tool_use recommend_card
    A-->>B: event status "Working out what each card earns"
    A->>C: POST /internal/agent/users/{id}/recommend
    C-->>A: engine result JSON
  end
  M-->>A: final text with [ref:...] markers
  A->>A: grounding check (one regeneration, else template)
  A->>C: POST /internal/chat/answers
  A-->>B: event answer {text, citations, outcome}, event done
```

## A. Entry and limits

`ChatService.start` (core-api) runs before any cost:

1. Question 1 to 1,000 characters.
2. `blocked(user)`: `ChatBudget.level()` sums this UTC month's `llm_call.cost_usd_micros` against
   `pointproof.chat.monthly-cap-usd` (the same `LLM_MONTHLY_CAP_USD`): under 70% open, 70 to 90% invited testers only,
   90% and up "form" (503 with `data.mode = "form"`).
3. `limiter.hit("chat", "user:"+id, 1 day, 30, ...)`: 429 past the quota.
4. Create the conversation (title = first 80 characters) or check it is the user's (404 otherwise).
5. History: the last 12 messages, trimmed to start with a question, and a summary line listing older questions (D5).
6. Store the question and return the `AiRequest`.

`ChatController.ask` then returns a `StreamingResponseBody`. `AiTurnRelay.relay` writes
`event: conversation` first (so a new chat can put `?c=<id>` in the URL), then copies the AI service's bytes as they
arrive. If the AI service is down or answers non-200, it sends and stores the apology "The assistant is not available
right now. The best-card form still works." An async dispatch rule in `SecurityConfig` lets the stream finish on a
request that was already authorised.

Tables (`V11__chat.sql`): `chat_conversation(user_id, title)`, `chat_message(role, text, citations jsonb, outcome)`,
`term_chunk(card_id, source_document_id, section, text, search tsvector)`.

## B. Tools

| Tool | Endpoint | Returns |
| --- | --- | --- |
| get_wallet | GET /internal/agent/users/{id}/wallet | cards held, `rules_verified` |
| classify_purchase | POST .../classify | category from dictionary or admin, `null` when unknown |
| recommend_card | POST .../recommend | the F5 answer: ranked cards, value, points, caps, sources |
| calculate_reward | POST .../calculate | one wallet card's option from the same answer |
| get_card_rules | GET /internal/agent/cards/{slug}/rules | the F4 published rules with sources |
| search_terms | GET /internal/agent/terms?q=&card= | up to 4 passages with url and date |
| compare_new_card | GET .../compare | the F12 advisor ranking |

The user id is in the path that the AI service builds from core-api's request (`ToolRunner(core, user_id)`), never
from the model's input. A 4xx from a tool goes back to the model as an error object so it can correct itself (for
example "give a category" for an unknown shop).

Terms passages (`TermChunks.chunk`): split on blank lines, a heading starts a new section, paragraphs join up to about
700 characters, nothing over 1,200. `SourceDocumentIntake.saveText` calls `replace`, which deletes the passages of
every document from the same source first, so search sees only the latest wording. Search ORs the question's words:
"annual fee waiver" becomes `annual | fee | waiver` and is ranked by `ts_rank` (D3).

## C. Agent loop

From `ai-service/app/chat/agent.py`:

```python
if response.stop_reason == "tool_use":
    if rounds >= MAX_ROUNDS or output_tokens > TURN_OUTPUT_TOKENS:
        checked, outcome = template(evidence), "limited"
        break
    rounds += 1
    messages.append({"role": "assistant", "content": [_block_dict(b) for b in response.content]})
    for block in response.content:
        if getattr(block, "type", "") != "tool_use":
            continue
        yield Event("status", {"text": STATUS.get(block.name, "Looking this up")})
        result = await runner.run(block.name, block.input)
        evidence.add(result)
```

- The request carries `system` as one block with `cache_control`, so the tool definitions and system prompt (which
  render before it) are cached; model and limits come from `models.yaml` (`chat: claude-haiku-5-5, effort low,
  max_tokens 1500`).
- The question and earlier user turns go through `mask()` (card numbers, phones, emails, UPI ids).
- Every call is logged to `llm_call` with purpose `chat` ($0 and model `mock` in mock mode). In live mode the client
  is the R1 `CappedClient`, so the monthly stop applies to chat too.
- A reply written before any tool ran is asked for once more (`_look_again`: the question, earlier
  questions and `LOOK_IT_UP`, but no earlier answers to copy); a second one becomes the template. A question
  back to the person passes, and so does declining a question with no card word in it (`ABOUT_CARDS`). Without this, a
  made-up reply with no figure in it had nothing to be checked against ([REAL D13](../decisions/REAL-local.md)).
- Each tool result ends with the exact `[ref:...]` markers the reply may cite (`Evidence.markers`).
- Mock mode: each file in `fixtures/llm/chat/` has `steps`, one per model call in the turn (C2).

## D. Grounding check

`check(reply, evidence)` in `grounding.py`:

1. Replace each `[ref:key]` with `[n]` if `key` is among the sources this turn's tools returned; otherwise record it
   as unknown and drop it.
2. Read every number in the reply (markers removed). Indian grouping and decimals are read as values: `₹1,50,000`
   is 150000, `80` equals `80.00`.
3. Each must be in `evidence.allowed`: numbers from the question, plus `claimable(data)` of each tool result: numeric
   values and numbers inside text values, except metadata like `fetched_at`, `id`, `rank` (C1).

A failure gets one regeneration with the reason. A second failure gives `template(evidence)`, built only from the
latest `recommend_card` or `calculate_reward` result.

## E. Screen and evals

`/ask/chat` (server component) loads the status, then either the thread (`?c=id`) or the earlier chats. `Chat.tsx`
posts to the route handler `/ask/chat/stream`, which adds the access token from the httpOnly cookie and passes
core-api's stream straight back. `parseSse` splits events; `segments` turns `[1]` into small raised buttons that open
the source sheet (the bank's sentence in serif italic, host, "as read on" date, link to the card page). The numbered
list under each answer repeats the sources as full-size tap targets. Templated answers carry the line "Built straight
from PointProof's figures". States: empty with three example questions, answering (status line), answered, template,
declined, quota reached (429 notice with the form link), paused (notice with the form link), signed out.

When a new chat gets its id, `Chat` keeps the same `Conversation` mounted, so an open source stays open; opening another
chat or "New chat" starts a fresh one ([REAL D14](../decisions/REAL-local.md)).

Evals: `uv run python -m app.evals.run_chat` scores the 25 labelled replies (14 bad caught, 0 false alarms);
`--questions --user-id <id>` asks the 12 Demo Bank questions through a running stack.

## Worked example (from `tests/test_chat.py`)

Question: "Which card for ₹1,500 at Starbucks?" with the recording `fixtures/llm/chat/starbucks.json`.

1. Step 1 of the recording asks for `recommend_card {"merchant": "Starbucks", "amount": 1500, "channel": "offline"}`.
   The browser gets `event: status` "Working out what each card earns".
2. The fake core returns the F5 answer: Demo Bank Gold value 80.00 (400 points, sources `dining-10x` and
   `statement-credit`), Demo Cashback 15.00.
3. Step 2 replies: "Use Demo Bank Gold: it earns ₹80.00 here, as 400 Reward Points at ₹0.20 each
   [ref:demo-bank-gold/dining-10x] [ref:demo-bank-gold/statement-credit]. Your Demo Cashback would earn ₹15.00."
4. Numbers 80.00, 400, 0.20 (in the statement-credit quote) and 15.00 are all allowed; both keys are known. Outcome
   `grounded`; markers become `[1] [2]`.
5. The answer is posted to core-api, then sent as `event: answer`.

If step 3 had said ₹85.00, the check would fail with "the numbers 85", the model would get one more try, and a second
failure would produce "Demo Bank Gold: ₹80.00 [1]. Demo Cashback: ₹15.00." (`test_two_failures_give_the_templated_answer_from_tool_output`).

## How it is tested

| Test | Pins down |
| --- | --- |
| `core-api/.../chat/ChatIT` (6) | tools answer like the app, terms passages and search, a relayed turn with history and ownership, quota and budget refusals, apology when the AI service is down, budget levels |
| `chat/TermChunksTest` (3) | sections, passage size, OR query |
| `ai-service/tests/test_chat.py` (23) | recorded turns, citations, decline, regeneration, template, round limit, no model, masking and history, endpoint auth and SSE, number reading, rupee formatting |
| `tests/test_chat_eval.py` (3) | grounding gate, question scoring, live runs need `--spend` |
| `web/src/lib/chat.test.ts` (4) | SSE parsing, citation segments, wording |
| `web/e2e/chat.spec.ts` (3) | answer with source sheet and follow-up, template and decline, paused state |

```
cd core-api && ./gradlew test --tests '*ChatIT' --tests '*TermChunksTest'
cd ai-service && uv run pytest tests/test_chat.py tests/test_chat_eval.py
cd web && npx vitest run src/lib/chat.test.ts && npx playwright test e2e/chat.spec.ts --trace off
```

## Questions to be ready for

1. **How can a chat about money be trusted if the model can make numbers up?** It never calculates: tools return
   engine figures, and code refuses any reply with a number or source the tools did not return, regenerating once and
   then building the answer from tool output.
2. **Why not stream tokens?** The check needs the whole reply; we stream progress instead (D2).
3. **Why full-text search instead of embeddings?** Few documents, users search in the bank's own words, and no model
   to host; the passages table can take a vector column later (D3).
4. **How do you stop the chat blowing the budget?** Quota per user, budget levels in core-api before a question is
   stored, the monthly stop around every live call, 4 rounds and 6,000 output tokens per turn, cached prompt.
5. **What did the eval catch?** Small numbers from dates and ids slipping through the check (C1).
6. **How is it tested without spending?** Recorded multi-step turns in mock mode, a fake core-api, and a labelled set
   of good and bad replies.
