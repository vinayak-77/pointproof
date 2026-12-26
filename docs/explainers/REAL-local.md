# PointProof for real on one computer: how it works

Built 2026-12-26. Decisions: [`REAL-local.md`](../decisions/REAL-local.md). Challenges:
[`REAL-local.md`](../challenges/REAL-local.md). How to run it: [`run-it.md`](../run-it.md). How to show it:
[`demo-guide.md`](../demo/demo-guide.md).

| Bundle | Question it answers | Where |
| --- | --- | --- |
| A. One command | How does everything start? | `pointproof.sh`, `infra/local/` |
| B. Real bank documents | How does a bank's page become checkable text? | `app/local/setup.py`, `app/fetch/`, `app/normalise/` |
| C. Reading the terms | Who reads them, and why can it be trusted? | `app/extraction/prepared.py`, `prepared/` |
| D. The free model | How does one local model do every AI step? | `app/llm/local.py`, `app/llm/mock.py` |
| E. Statements | How does an unknown layout become safe rows? | `app/statements/llm_reader.py`, `web/.../statements/[id]` |
| F. Sign-in | How does a real code reach a person for free? | `SmtpEmailSender`, `AccountConfig`, `web/src/app/signin` |
| G. Changes in terms | How is one changed clause found? | `app/changes/diff.py` |

(`app/` is `ai-service/app/`.)

```mermaid
flowchart LR
  P[pointproof.sh start] --> D[Docker: web, core-api, ai-service, worker, Postgres, Redis, object store]
  P --> O[Ollama on the computer: qwen3:8b]
  P --> S[setup: registers two cards]
  S --> C[core-api] -->|job| Q[(Redis)] --> W[worker]
  W -->|https| B[hdfc.bank.in, hsbc.bank.in]
  W -->|same text hash?| R[prepared reading]
  W -->|new wording| O
  W -->|rules + quotes| C --> A[person approves at /admin] --> U[wallet, ask, chat, statements]
  U --> C
```

## A. One command

`start` checks Docker, writes `infra/local/.env` once (random secrets, mode 600, git-ignored), checks Ollama, pulls
`qwen3:8b` if it is missing, creates the version with a larger context, starts the services and registers the cards.

```bash
curl -fsS "$OLLAMA/api/create" -d "{\"model\":\"$LOCAL_LLM_MODEL\",\"from\":\"$BASE_MODEL\",\"parameters\":{\"num_ctx\":$CONTEXT},\"stream\":false}"
```

The new name shares the downloaded weights, so it takes no extra disk. Services start in order by health checks. Only
the web app has a port, on `127.0.0.1`.

## B. Real bank documents

`setup.py` does what a person does at `/admin/cards/new`, through the same endpoints: the card, two source URLs, and
examples worked out by hand. It never approves anything. Running it again changes nothing.

The worker fetches each URL. The host must be on the allow-list (`issuers.yml`), at every redirect. A PDF then goes
through two steps:

1. **Pages** (`pages.py`). `...services-guide.pdf#page=2,22-24` keeps 4 pages of 88. The fragment never goes to the bank.
2. **Columns** (`columns.py`). For each position across the middle of the page it counts the words that cross it. One wide
   empty strip means two columns of prose, and each side is read on its own. Several strips mean a table.

```python
if not strips or (len(strips) > 1 and len(strips[1]) * 2 > len(strips[0])):
    return None
```

That line says: if the second widest strip is more than half the widest, this is a table, so read straight across.

## C. Reading the terms

```mermaid
flowchart TD
  T[normalised texts] --> H[SHA-256 of each]
  H --> M{same hashes as prepared/card.json?}
  M -->|yes| P[stronger model's reading]
  M -->|no| L[local model reads now]
  P --> V[core-api: schema + each quote found in the text]
  L --> V --> R[person approves each rule] --> G[hand-worked examples must pass] --> PUB[published]
```

```python
if raw["text_sha256"] != text_hashes(documents):
    return None
```

A prepared reading gets no special trust. It passes the same checks, and the draft page shows "read by claude, 26 Dec 2026".
The hash means it can never describe text that the bank has since changed.

### Worked example: ₹4,000 at Myntra on Regalia Gold

1. Terms: 5 points per full ₹200, 5X at Myntra, the bonus capped at 5,000 points a month.
2. Steps: floor(4000 / 200) = 20. Base: 20 × 5 = 100 points. At 5X: 500 points, of which 400 are bonus.
3. The cap applies to the bonus only, and 400 is under 5,000. Total: 500 points.
4. The redemption rate in the rules gives ₹75.00. Live+ earns 1.5% at Myntra (it is left out of the 10%), so ₹60.00.
5. Regalia Gold wins. The same purchase is one of the examples that must pass before the card can be published.

At Starbucks for ₹1,500 it is the other way round: Live+ gives 10%, ₹150, and Regalia Gold 35 points, ₹5.25.

## D. The free model

`client_for` in `mock.py` picks the client by `LLM_MODE`: `mock` for tests, `local` here, `live` for a paid key. Two paths
lead to Ollama:

| Call | Endpoint | Why |
| --- | --- | --- |
| Chat | `/v1/messages` (Claude-compatible) | needs tools; same SDK and agent code as the paid model |
| Terms, statements, change labels | `/api/chat` | needs an enforced JSON schema, which the other endpoint ignores |

`LocalClient` has the same two methods the code already calls and returns an object shaped like a Claude message, so the
callers do not know the difference:

```python
"format": schema,
# Too long is an error, never a document read half way.
"truncate": False,
"shift": False,
```

A connection error is retried by the job queue; a 4xx fails the job for good. Calls are logged as
`local/pointproof-qwen3-8b` at $0.

What keeps a small model safe is after the call: quotes against the text, amounts against the statement, figures in chat
against the engine's output, no chat answer before a lookup (D13), and a person's approval.

## E. Statements

1. The PDF's text is masked: names found by label, address lines with a PIN code, card digits, phones, emails, UPI ids.
2. It is cut into parts of at most 12,000 characters, only between lines.
3. The model copies rows into a fixed schema.
4. Code checks each row: a valid date, an amount that is printed on the statement, and not a bank charge.
5. core-api categorises and prices the rows. The PDF is deleted.

```python
if row.kind == "debit" and _BANK_CHARGE.search(description):
    continue
if amount not in printed:
    log.warning("left out a row whose amount is not printed on the statement")
    continue
```

While this runs, `RefreshWhileReading` asks for the page again every 5 seconds, only when the tab is visible.

**Worked example** (a made-up statement in a layout the app had never seen): 10 rows were printed. 9 came back, all right,
and the tenth, "FCY MARKUP FEE", was left out on purpose. The report said Regalia Gold earned ₹327.75 and the best card for each
purchase ₹1,370.10. Live+'s ₹1,200 monthly cap shows in it: ₹84.50 went to Swiggy, so Reliance Digital got only
₹1,115.50 of its 10%.

## F. Sign-in

Codes are random, stored hashed, valid for 10 minutes. `AccountConfig` makes one of two senders:

| `SMTP_HOST` | Sender | How the person gets the code |
| --- | --- | --- |
| set | `SmtpEmailSender` | by email from their own mailbox |
| blank | `LoggingEmailSender` | `./pointproof.sh code` reads it from the log |

If the mail server fails, the user sees "we could not send the email", and the log has the error type only, because a mail
server's message can repeat the address.

## G. Changes in terms

`diff.py` compares two versions by section, then by block. A paragraph, a table row, a numbered clause and a bullet are each
one block. Clause numbers are ignored, so one new clause does not mark all the later ones as changed. Code decides what
changed; the model only labels it, and any figure in its summary must appear in the text.

The check runs once a day. It starts at 02:30 and repeats every hour, so a laptop that was asleep catches up; the
`radar_run` row for the date makes every later run that day do nothing (D12). A page whose readable text is the same is unchanged, even when its
hidden HTML is not (D15).

## How it is tested

| Test | Holds |
| --- | --- |
| `test_local.py` | the request sent to Ollama, a cut answer, too long, Ollama stopped |
| `test_real_cards.py` | prepared readings: every rule has a quote, used only for the same text; `setup` never approves; pages and columns |
| `test_statements.py` | masking, parts, bank charges, unprinted amounts |
| `test_changes.py` | one clause is one passage |
| `EmailSenderTest` | which sender is used, and what is logged when mail fails |
| `statements.spec.ts` | the report appears without a reload |

These run in CI with made-up data and no model. The whole app was also run by hand on 2026-12-26 with the banks' real pages
and the real model: review, publish, sign-in, wallet, best card, statement and chat. On an M4 Mac with 16 GB it builds in
about 80 seconds and starts in 37, and both cards' terms are fetched and read. Not tested: a real Gmail account and a real
person's statement. What to try by hand: [test checklist](../demo/test-checklist-real.md).

## Interview questions

1. **Why not let the free model read the terms?** We tried. It returned perfect JSON with a base rate of 10% where the bank
   says 1.5%. A schema checks shape, not truth.
2. **Is a stored reading not a shortcut?** It is a cache keyed by the document's hash, with the same checks and review as any
   other. When the bank changes a word, it stops applying.
3. **How do you know a quote is real?** core-api looks for it in the fetched text. No match, and the rule is flagged.
4. **Where can this still be wrong?** A person can approve a wrong rule. The hand-worked examples are the second net.
5. **Why not send the PDF page as an image?** Then there is no text to check a quote against.
6. **What would you change with a budget?** Paid extraction for new cards, behind the same interface, with the $5 cap that is
   already in the code.
