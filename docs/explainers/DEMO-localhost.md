# Localhost interview demo: how it works

Built 2026-12-26. Decisions: [`DEMO-localhost.md`](../decisions/DEMO-localhost.md). Challenges:
[`DEMO-localhost.md`](../challenges/DEMO-localhost.md). What to click: [`demo.md`](../demo.md). Screenshots:
`docs/screenshots/demo/`.

## Bundles

| Bundle | Where |
| --- | --- |
| A. One command | `demo.sh`, `infra/demo/` |
| B. Demo Bank and the seed | `ai-service/app/demo/`, `ai-service/fixtures/llm/extract/` |
| C. Free chat model | `ai-service/app/chat/agent.py`, `app/llm/mock.py` |
| D. Demo sign-in and cookies | `AuthProperties`, `EmailCodes`, `web/src/lib/cookies.ts`, `web/src/app/signin` |
| E. Faults found by running it all | `AiTurnRelay`, `app/worker/consumer.py` |

```mermaid
flowchart LR
  S[demo.sh start] --> C[Docker Compose: 7 services]
  S --> SEED[seed]
  SEED -->|admin and user HTTP endpoints| CORE[core-api]
  CORE -->|job| R[(Redis)] --> W[worker]
  W -->|www.demo-bank.example| F[pages in bank_pages/]
  W -->|recorded extraction + quotes| CORE
  B[Browser on localhost:3000] --> WEB[web] --> CORE
  CORE --> AI[ai-service chat] -->|local mode| O[Ollama on the Mac]
  AI -->|mock mode| REC[recordings]
  T[demo.sh change-terms] -->|demo:terms-changed| R
```

## A. One command

`demo.sh start` does five things: checks Docker, writes `infra/demo/.env` once with `openssl rand` secrets (file mode
600, git-ignored), picks the chat mode, runs `docker compose up -d --wait`, then runs the seed.

```bash
pick_model() {
  export LOCAL_LLM_MODEL=$MODEL LLM_MODE=mock
  if curl -fsS -m 3 http://localhost:11434/api/tags 2>/dev/null | grep -q "\"$MODEL\""; then
    LLM_MODE=local
  fi
}
```

Startup order comes from health checks: stores, then core-api (which runs Flyway), then the rest. Only `web` has a port,
bound to `127.0.0.1`. The three images copy just what each service needs; core-api's build keeps Gradle's downloads in a
cache mount, and the web image gives `.next` to the unprivileged user because Next writes its page cache there.
`reset` removes this project's own volumes (`pointproof-demo`), never the development ones. `POINTPROOF_ISSUERDOMAINS_0`
replaces the list of real banks, so the demo can only register the fictional one.

## B. Demo Bank and the seed

`DemoBankFetcher` wraps the real fetcher and answers one host from files:

```python
if parts.hostname != HOST:
    fetched: Fetched = await self._real.fetch(url, kind_hint)
    return fetched
file = page_file(parts.path, bool(await self._redis.exists(CHANGED_KEY)))
```

`page_file` only accepts names of files that exist, so a path cannot escape the folder. Everything after the fetch is the
real product: normalising, hashing, extraction (recorded), the quote check, the review queue and publishing.

`seed.py` then works through HTTP:

1. Registers Gold, Cashback and Everyday, and waits for each draft.
2. Adds three golden examples per card with hand-written answers, approves each item as `demo-seed`, publishes. It stops
   if any item is a real problem rather than a new rule.
3. Signs in as the demo user: wallet of Gold and Cashback, a spending profile, six purchases, two lots of points (one
   expires in 25 days), and a statement from two months ago.
4. Writes `infra/demo/out/demo-statement.pdf`, last month's statement, to upload live. `statement_pdf.py` writes the PDF
   with the standard library.

Dates are relative to today in IST, so reminders and the renewal verdict are due whenever the demo is run. A second run
changes nothing. A half-filled user stops it with "run `./demo.sh reset`".

### Worked example: the bank changes its terms

| | Before | After `change-terms` |
| --- | --- | --- |
| Dining | 10X, bonus capped at 2,500 a cycle | 5X, capped at 1,500 |
| No points on | fuel, rent, wallet loads | also insurance and utilities |
| Fee waived at | ₹3,00,000 a year | ₹5,00,000 a year |

₹1,500 at Starbucks earned 400 points (₹80.00 at ₹0.20) and now earns 200 (₹40.00). "Read the terms again" queues the
fetch; the new hash gives a new extraction and a draft of version 2; the diff finds four changed passages. After the six
rules are approved and published, the radar prices the difference on the user's profile: about ₹2,880 a year less.

## C. Free chat model

`LLM_MODE=local` changes the client and its options, not the agent:

```python
if self._local_model:
    # A small local model answers in seconds without thinking. Ollama has no prompt caching.
    return {"model": self._local_model, "thinking": {"type": "disabled"}, "system": SYSTEM}
```

The tools, the round limit and the grounding check are the same as for Claude. A number the tools did not return gets one
rewrite, then an answer built from the engine's output. If Ollama is not running, the user gets the apology text, because
connection and status errors from the SDK are now turned into the service's own error types. Calls are logged as
`local/qwen3:8b` at $0.

**Tested so far against a fake server only**, which answers in the Claude format. See the PR for whether a real model
has been tried.

## D. Demo sign-in and cookies

```java
public String demoCodeFor(String email) {
    return !demoEmail.isEmpty() && demoEmail.equals(email) ? demoCode : null;
}
```

`EmailCodes` uses that code instead of a random one; hashing, expiry and attempt limits are unchanged. Both settings are
blank by default, one without the other stops startup, and a warning is logged when on. `/signin` shows the address and
code only when they are set. `secureCookies()` is `true` in production unless `LOCAL_HTTP=true`.

## E. Faults found by running it all

| Fault | Fix | Test |
| --- | --- | --- |
| Chat got 400 from uvicorn on Java's HTTP/2 upgrade | HTTP/1.1 in `AiTurnRelay` | `ChatIT` fake server refuses an upgrade |
| Worker's Redis read timed out as it waited | 30 s client timeout | `test_consumer.py` |
| Jobs queued before the first worker were skipped | group starts at `0` | `test_consumer.py` |
| Stale recording after new terms | `rewrite.json` has no answer | `test_chat.py` |

## How it is tested

`test_demo.py` (pages, quotes, statement), `test_chat.py` (local mode), `test_consumer.py`, `AuthPropertiesTest`,
`DemoSignInIT`, `cookies.test.ts`. The whole stack was also run in Docker and walked through in a browser: every page,
chat, a statement upload, and the terms change up to the notification. That walk is by hand, not in CI.

## Interview questions

1. **Why does the demo go through HTTP and not insert rows?** The data then has real sources, versions and history, and
   each start tests the whole system.
2. **How can a weak local model be safe with money?** It never supplies a number. Figures come from the engine, and the
   check blocks any it did not get from a tool.
3. **What did running everything together find?** Chat had never worked over a real connection: the fake server in the
   tests was kinder than uvicorn.
4. **Why start a consumer group at 0?** `$` skips whatever was queued before the group existed. Jobs are idempotent, so
   reading from the start is safe.
5. **Could the fixed sign-in code reach production?** It needs two settings that are blank by default, and it logs a
   warning. What remains is a person setting both, which the docs say never to do.
