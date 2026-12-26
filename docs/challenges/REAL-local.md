# PointProof for real on one computer: challenges

C1 to C6 came from replacing fictional data with real banks, real documents and a real model. C7 to C9 are product faults
found the first time every service ran together.

## C1. The free model read a real card's terms wrongly, in perfect JSON

- **Task:** real cards, 2026-12-26
- **Problem:** `qwen3:8b` read HSBC Live+ and returned a valid rule set with a base rate of 10% (it is 1.5%), a wrong cap
  period, and invented redemption options. 4 of its 10 quotes were not in the document.
- **Why it was hard:** a schema guarantees shape, not truth. The output looked as good as a correct one.
- **What we tried:** Ollama's enforced schema, a larger context, and only the four pages that matter. The format was
  fixed each time; the meaning was not.
- **Resolution:** a stronger model read the two cards once, and its answer is used only while the bank's text has the same
  hash (D4). The quote check would have flagged the invented quotes, and a person still approves every rule.
- **Lesson:** match the model to the cost of its mistakes. A small one is fine for copying rows that code can check, and not
  for deciding what a contract means.

## C2. Two-column pages turned into sentences no one wrote

- **Task:** real cards, 2026-12-26
- **Problem:** text from HSBC's guide mixed the left and right column on each line, so no quote matched.
- **Why it was hard:** the text looked fine at a glance, because each half line was real.
- **What we tried:** splitting at the middle whenever there was a gap. That broke the merchant category tables, whose
  cells also have gaps, and separated each code from its name.
- **Resolution:** a page is split only when one empty strip clearly dominates; a table has several (D7). Tests hold both.
- **Lesson:** test a layout rule on the pages it must leave alone.

## C3. The endpoint that looked compatible ignored the schema

- **Task:** local model for documents, 2026-12-26
- **Problem:** Ollama's Claude-compatible endpoint accepted `output_config.format` and answered with prose.
- **Why it was hard:** no error. The setting was simply not used.
- **What we tried:** the same request on both endpoints, side by side.
- **Resolution:** requests with a schema go to `/api/chat`, which enforces it (D2).
- **Lesson:** "compatible" means the fields someone tested. Check the one you depend on.

## C4. Both banks had moved to new web addresses

- **Task:** real cards, 2026-12-26
- **Problem:** pages came from `hdfc.bank.in` and `hsbc.bank.in`, which our list of allowed banks refused.
- **Why it was hard:** the old addresses still redirect, so a browser hides it. Our fetcher checks every redirect.
- **What we tried:** the old addresses first, and reading where they led.
- **Resolution:** both domains were added to `issuers.yml`. Only India's banks can register a `.bank.in` name.
- **Lesson:** a strict allow-list is right, and it needs a real page now and then to stay right.

## C5. The change detector lost a halved cap

- **Task:** checking change labels with the real model, 2026-12-26
- **Problem:** three edits were made to HDFC's real terms as a test. The 5X cap going from 5,000 to 2,500 a month was not
  reported.
- **Why it was hard:** the detector had found it. The PDF has no blank lines, so the whole page was one passage, and the
  model named only two of the three changes in it.
- **What we tried:** looking at the passages before blaming the model.
- **Resolution:** each clause is its own passage and its number is ignored (D9). The same test now gives three passages
  and three labels, the cap among them.
- **Lesson:** give a small model small questions. Let code do the splitting.

## C6. A statement showed a bank fee as a purchase, and half a name

- **Task:** statement test with the real model, 2026-12-26
- **Problem:** "FCY MARKUP FEE" earned rewards in the report, and "UPI-RAVI" was left in a description.
- **Why it was hard:** all rows were copied correctly, so the reading looked perfect. The name was missed because its label
  stood in the middle of a line.
- **What we tried:** a made-up statement in a layout with no parser, with a fee, a refund and a name in awkward places.
- **Resolution:** charges are recognised by pattern and left out (D8). A labelled name is found anywhere in a line.
- **Lesson:** check what the numbers mean as well as whether they were read.

## C7. Chat had never worked against the real AI service

- **Task:** first run of all services together, 2026-12-26
- **Problem:** every question answered "The assistant is not available right now". core-api logged
  `AI service answered 400`; the AI service logged `Unsupported upgrade request` and `Invalid HTTP request received`.
- **Why it was hard:** both sides passed their own tests. `ChatIT` uses a small Java server that ignores the upgrade
  header, and the Python tests call the app without a network.
- **What we tried:** reading both logs side by side; the pair of messages pointed at the connection, not at the code.
- **Resolution:** Java's `HttpClient` asks to upgrade to HTTP/2 by default and uvicorn rejects that on a request with a
  body. `AiTurnRelay` now uses HTTP/1.1. The fake server in `ChatIT` answers 400 to an upgrade, as uvicorn does, so
  the fault cannot come back unseen.
- **Lesson:** a fake that is kinder than the real service hides the fault it should catch.

## C8. The worker dropped its Redis connection every few seconds

- **Task:** first run of all services together, 2026-12-26
- **Problem:** `redis.exceptions.TimeoutError: Timeout reading from redis:6379` in the worker log while idle.
- **Why it was hard:** work still got done, so nothing looked wrong. A job delivered at the moment of the timeout would
  have waited 10 minutes to be claimed again.
- **What we tried:** printing the connection's defaults, which showed `socket_timeout` is 5 seconds in this redis-py.
- **Resolution:** the worker waits up to 5 seconds inside one read, the same moment the client gives up. Its client now
  waits 30 seconds (`redis_for_worker`), with a test that keeps it longer than the read.
- **Lesson:** a blocking call needs a client timeout longer than the time it is allowed to block.

## C9. Jobs queued before the worker's first start were skipped

- **Task:** first run of all services together, 2026-12-26
- **Problem:** found while reading the consumer for C8: its group was created at `$`, meaning "only new messages". On a
  fresh install, jobs queued before the worker first connected would never run, and the first start could wait forever.
- **Why it was hard:** in development the worker had always started once before, so the group already existed.
- **What we tried:** a test that queues a job first and starts the worker second.
- **Resolution:** the group starts at `0`. An existing group keeps its place, and jobs are safe to receive twice.
- **Lesson:** test the empty first start; it happens once per server and never in development.

## C10. The small model answered without looking anything up

- **Task:** asking the real model three questions in the browser, 2026-12-26
- **Problem:** "Do my cards give airport lounge access?" ended in the standard reply. A replay showed no tool call at all
  and made-up sources such as `[ref:terms/12345]`. Asked again without earlier messages, it said the question was off
  topic.
- **Why it was hard:** the check had done its job, so nothing wrong was shown. Reading why it passed or failed showed a
  gap: a made-up answer with no number and no source would have been let through. Recorded answers always call their
  tools, so no test could show this.
- **What we tried:** naming benefits and terms in the prompt, which helped only a first question. Sending the reply back
  made the model search, but for the topic of an earlier question. Asking without the earlier answers fixed the search,
  and then the model misspelt the source keys.
- **Resolution:** a reply before any lookup is asked for once more without earlier answers to copy, then replaced
  ([D13](../decisions/REAL-local.md)). Each tool result now ends with the exact source markers to copy. A search limited
  to a misspelt card searches every card. Lounge, fee and best-card questions then came back right with their sources.
- **Lesson:** a check that compares claims with evidence must also ask whether there is any evidence.

## C11. The first answer's source sheet closed by itself

- **Task:** GitHub checks of PR #27, 2026-12-26
- **Problem:** two chat browser tests failed in one of two runs of the same commit, and passed locally.
- **Why it was hard:** it looked like a slow test machine. The failure was real: after the first answer the page refreshed,
  the chat went from "new" to its own id, and React rebuilt it. Anyone who opened a source in that moment lost it.
- **What we tried:** reading which element disappeared, rather than raising the time limit.
- **Resolution:** the chat keeps its place ([D14](../decisions/REAL-local.md)); the test now waits for that refresh with
  the sheet open.
- **Lesson:** a test that fails sometimes may be describing something users see sometimes.

## C12. An unchanged bank page asked for a new review

- **Task:** the first daily check that ran by itself, 2026-12-26
- **Problem:** HSBC's page came back as "changed" 30 minutes after the first fetch, and a second draft of the same rules
  was waiting for review. The comparison of the two texts had found 0 changed passages.
- **Why it was hard:** every part said it had succeeded. The change check compared a hash of the page's bytes, and HSBC
  serves copies of the page whose hidden ids in the footer differ (`srch_link_3`, `content_link_3` or none). HDFC's page
  did not differ, and neither does any test page.
- **What we tried:** hashing the stored readable text of both fetches: the same, 6,925 characters.
- **Resolution:** the worker also sends a hash of the readable text, and core-api treats equal text as unchanged
  ([D15](../decisions/REAL-local.md)). A later real fetch brought a third copy and was reported as unchanged.
- **Lesson:** decide what "changed" means to the person who has to act on it, not to the file.

### C13. The wallet offered a form that could never work

- **Problem:** walking the app with real cards, Live+ (cashback) showed "Add points". Saving gave "This card earns cashback, not points" with the field name `wallet_card_id` on screen.
- **Why it was hard to see:** the rule was tested in core-api, and the browser tests only ever added points to a points card.
- **What was tried:** the first idea was a clearer message, but the form itself was the fault.
- **Resolution:** the wallet card now says whether it earns points (F10 D6), with a Java test and a browser test.
- **Lesson:** a test plan walked by hand on real data finds what tests per feature miss.
