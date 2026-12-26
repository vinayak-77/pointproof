# PointProof for real on one computer: decisions

2026-12-26. Vinayak asked for everything to work for real, with nothing mocked or fictional, at ₹0. This replaces the
fictional localhost demo of the same day (PR #26). Made by Claude, open for his review.

## Open assumptions (answer these first)

1. **The first two cards are HDFC Regalia Gold and HSBC Live+.** Say which cards you hold and they can be added.
2. **"A month" in HSBC's cap is read as a calendar month.** HSBC does not say which kind of month it means.
3. **HDFC's page says both 5 points and "4RPs" per ₹200.** The rules use 5, which is what the terms PDF says.
4. **Fees and interest on a statement are left out of the report** because no card earns on them (D8).

### D1. One script and a separate Docker Compose stack

- **Area:** infra
- **Decision:** `pointproof.sh start` runs all services from `infra/local/`, makes random secrets on first run, checks
  Ollama and creates the model. Only the web app has a port, on 127.0.0.1. `reset` asks for "yes" first.
- **Why:** one command, and the data is now a person's own, so deleting it must be deliberate.
- **Alternatives considered:**
  1. Start each service from its folder. Not chosen: four terminals and three toolchains.
  2. A free cloud server. Not chosen: Vinayak said localhost is enough, and real statements would leave the computer.
  3. Run Ollama in Docker as well. Not chosen: Docker on a Mac cannot use the graphics chip, so it would be far slower.
- **Revisit if:** R1-S1 (deploy) is built.

### D2. The local model does every AI step, through Ollama's own endpoint where a schema is needed

- **Area:** AI
- **Decision:** `LLM_MODE=local` now covers extraction, statements and change labels as well as chat. `LocalClient`
  turns a structured-output request into Ollama's `/api/chat` with `format`; chat keeps the Claude-compatible endpoint.
- **Why:** checked on Ollama 0.40.26: the Claude-compatible endpoint ignores a JSON schema and answers prose, while
  `/api/chat` enforces it. The code around the call (budget, log, checks) stays the same for every mode.
- **Alternatives considered:**
  1. Ask for JSON in the prompt and parse it. Not chosen: a small model breaks the format often.
  2. A hosted free tier. Not chosen: statements would leave the computer, and free tiers may train on the content.
  3. Move chat to `/api/chat` too. Not chosen: it works now with the same SDK and tools as the paid model.
- **Revisit if:** the Claude-compatible endpoint starts to enforce schemas.

### D3. One model with a 16,384-token context, and too long is an error

- **Area:** AI
- **Decision:** `pointproof.sh` creates `pointproof-qwen3-8b` from `qwen3:8b` with that context. Requests set
  `truncate` and `shift` to false. Long statements are read in parts of 12,000 characters.
- **Why:** Ollama's default silently drops the start of a long text, so half a document would look like a full read. One
  context size also stops it reloading the model between a chat question and a statement.
- **Alternatives considered:**
  1. A larger context. Not chosen: with 5 GB of model it would not fit next to Docker on a 16 GB Mac.
  2. Set the context per request only. Not chosen: the chat endpoint has no such setting.
- **Revisit if:** the computer has more memory.

### D4. A card's terms are read once by a stronger model, and used only while the bank's words are the same

- **Area:** AI, process
- **Decision:** `ai-service/prepared/<card>.json` holds one extraction with the SHA-256 of every text it was read from.
  The worker uses it only when the documents it has just fetched give exactly the same hashes. Otherwise the local
  model reads them. The draft shows who read it, core-api checks each quote, and a person approves each rule.
- **Why:** the local model misread HSBC's terms (challenge C1). CLAUDE.md already allows a stronger model for one-off
  extraction. The hash ties the answer to real text fetched now, so it cannot outlive a change in the terms.
- **Alternatives considered:**
  1. Use the local model's reading. Not chosen: 10% as the base rate and invented quotes would cost the reviewer more
     time than typing the rules.
  2. Paid API calls. Not chosen for now: the ask is ₹0. The code path is there (`LLM_MODE=live`).
  3. Type the rules straight into the database. Not chosen: no source, no quote check, no review.
- **Revisit if:** money is available for extraction, or a better model fits on the computer.

### D5. The page list of a PDF lives in its URL

- **Area:** AI, backend
- **Decision:** `guide.pdf#page=2,22-24` tells the worker which pages to keep.
- **Why:** HSBC's guide has 88 pages, and four hold the rules. The fragment is stored with the source, shown to the
  reviewer, opens at the right page in a browser and is never sent to the bank. No database change was needed.
- **Alternatives considered:**
  1. A new column. Not chosen: a migration and form field for the same fact.
  2. Let the model find the pages. Not chosen: it is slow, and a missed page is a missed rule.
- **Revisit if:** banks move pages around often.

### D6. Real sign-in codes: by email with your own mailbox, or from the log

- **Area:** backend, frontend
- **Decision:** the fixed demo code is gone. Every code is random. With `SMTP_*` set it is emailed; without, core-api
  logs it and `./pointproof.sh code` prints it. The sign-in page says which one applies.
- **Why:** a mailbox costs nothing and needs no provider account. The log path keeps the first run free of setup.
- **Alternatives considered:**
  1. Keep the fixed code. Not chosen: it is a fake sign-in and a risk if it reached a server.
  2. An email API's free tier. Not chosen: it needs a domain to send from.
  3. A local mail catcher. Not chosen: one more service to show the same code.
- **Revisit if:** the app is put on a server.

### D7. Two-column PDF pages are read one column after the other

- **Area:** AI
- **Decision:** `columns.py` looks for one clear empty strip in the middle of a page and reads each side on its own.
  Pages with several strips are tables and are read across.
- **Why:** read straight across, every line mixed two sentences and no quote could be found (challenge C2).
- **Alternatives considered:**
  1. pdfplumber's layout mode. Not chosen: it keeps the columns side by side with spaces.
  2. Send the page as an image to a vision model. Not chosen: nothing left to check a quote against.
- **Revisit if:** a bank uses three columns.

### D8. Only purchases on a statement are priced

- **Area:** AI
- **Decision:** a debit row that names a bank charge (annual, late, markup or processing fee, interest, GST) is left out
  in code. So is any row whose amount is not printed on the statement.
- **Why:** a fee counted as a purchase would earn points it never earns. A pattern is checkable; a model's opinion is not.
- **Alternatives considered:**
  1. A third kind, `fee`, in the database. Not chosen: nothing would use it yet.
  2. Ask the model to skip fees. Not chosen: it forgets sometimes, and nothing would notice.
- **Revisit if:** users want to see what their card charged them.

### D9. The change detector compares single clauses

- **Area:** AI
- **Decision:** a numbered clause or a bullet is its own block, and its number is ignored when comparing.
- **Why:** bank PDFs have no blank lines, so a whole page was one passage and a changed cap got lost in it (C5).
- **Alternatives considered:**
  1. Compare line by line. Not chosen: a reflowed paragraph would look changed.
  2. Give the model the whole page. Not chosen: that is what missed the change.
- **Revisit if:** a bank numbers its clauses in another way.

### D10. A statement page updates itself while the statement is read

- **Area:** frontend
- **Decision:** while the status is `parsing`, the page asks the server again every 5 seconds and says it can take a few
  minutes.
- **Why:** the local model needs minutes, and the page looked finished and empty.
- **Alternatives considered:**
  1. Server-sent events. Not chosen: a new channel for one state change.
  2. Only a notification. It exists already, but the person is looking at this page.
- **Revisit if:** reading becomes fast enough to wait for.

### D11. `LOCAL_HTTP=true` allows session cookies on plain http

- **Area:** frontend
- **Decision:** production builds keep https-only cookies unless it is set, which only `infra/local` does.
- **Why:** Safari drops https-only cookies on `http://localhost`, so sign-in would fail without a message.
- **Alternatives considered:**
  1. Tell people to use Chrome. Not chosen: easy to forget.
  2. A local certificate. Not chosen: it needs a trusted root installed.
- **Revisit if:** the local app is ever served over https.

### D12. Daily jobs also run every later hour of the day

- **Area:** backend
- **Decision:** the check of bank terms, reminders, renewal verdicts and account purge start at their usual time and then
  repeat every hour until midnight.
- **Why:** a laptop is asleep at 02:30, so the check of bank terms would never have run. Each job was already safe to
  repeat: the radar claims the date once, and each notification has a key that is sent once.
- **Alternatives considered:**
  1. Run them once at startup. Not chosen: Docker keeps running while a laptop sleeps, so there may be no startup.
  2. A scheduler that stores missed runs, such as Quartz. Not chosen: new tables for what one row already does.
- **Revisit if:** a job is added that is not safe to repeat.

### D13. A chat answer counts only after the model has looked something up

- **Area:** AI
- **Decision:** a reply written before any tool ran is asked for once more, with "look it up" and with the
  earlier questions but not the earlier answers. A second one is replaced by the
  standard reply. Two replies are allowed without a lookup: a question back to the person, and declining a question that
  has no card word in it (fee, lounge, points and so on).
- **Why:** the check on figures compares a reply with what the tools returned. A reply with no number and no source, such
  as "both cards give lounge access", had nothing to compare, so it would have been shown.
- **Alternatives considered:**
  1. Only a stricter prompt. Not chosen alone: the small model still skipped its tools sometimes.
  2. Force a tool call on every question. Not chosen: Ollama's Claude-compatible endpoint does not enforce it, and a
     question about shares needs no lookup.
  3. Always search the terms before the model runs. Not chosen: slower on a laptop for questions that never need it.
- **Revisit if:** chat moves to the paid model and this never triggers.

### D14. A chat that has just started stays on screen when it gets its address

- **Area:** frontend
- **Decision:** `Chat.tsx` starts afresh for another chat, but not when the chat started on this page receives its id.
- **Why:** the page refreshed after the first answer and rebuilt the chat, which closed an open source and could lose a
  follow-up already sent (C11).
- **Alternatives considered:**
  1. Do not refresh after an answer. Not chosen: the list of earlier chats and the question count would go stale.
  2. Never start afresh. Not chosen: "New chat" would keep showing the old one.
- **Revisit if:** each chat gets its own route.

### D15. A bank page is unchanged when its readable text is unchanged

- **Area:** backend
- **Decision:** `terms.fetch` sends `text_sha256`, the hash of the normalised text. `SourceDocumentIntake` compares it with
  the hash of the stored text; equal bytes or equal text both mean unchanged.
- **Why:** HSBC serves copies of one page whose hidden ids differ, so comparing bytes asked for reviews of nothing (C12).
- **Alternatives considered:**
  1. Strip known changing parts of the HTML before hashing. Not chosen: each bank needs its own list, and it goes stale.
  2. Compare after the extract job was queued. Not chosen: the draft would already exist, or be made and withdrawn.
  3. A `text_sha256` column. Not chosen: the text is stored, so a migration would repeat a fact.
- **Revisit if:** a bank changes something that matters outside the page's text, such as an image of the fee table.

### D16. A made-up statement for showing, never loaded by the app

- **Area:** docs
- **Decision:** `docs/demo/sample-statement.pdf` is marked as a sample. A person uploads it like any other file.
- **Why:** the reading, masking and report are real, and a real statement should not be on a shared screen.
- **Alternatives considered:**
  1. Use Vinayak's own statement in demos. Not chosen: it shows real spending to an interviewer.
  2. Load the report at the first start. Not chosen: a result nobody uploaded is the demo data he asked to remove.
