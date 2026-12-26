# Localhost interview demo: challenges

Running every service together for real showed faults that a full set of passing tests had not. C1 to C3 were in the
product itself; C4 is in the demo's recordings.

## C1. Chat had never worked against the real AI service

- **Task:** localhost demo, 2026-12-26
- **Problem:** every question answered "The assistant is not available right now". core-api logged
  `AI service answered 400`; the AI service logged `Unsupported upgrade request` and `Invalid HTTP request received`.
- **Why it was hard:** both sides passed their own tests. `ChatIT` uses a small Java server that ignores the upgrade
  header, and the Python tests call the app without a network.
- **What we tried:** reading both logs side by side; the pair of messages pointed at the connection, not at the code.
- **Resolution:** Java's `HttpClient` asks to upgrade to HTTP/2 by default and uvicorn rejects that on a request with a
  body. `AiTurnRelay` now uses HTTP/1.1. The fake server in `ChatIT` answers 400 to an upgrade, as uvicorn does, so
  the fault cannot come back unseen.
- **Lesson:** a fake that is kinder than the real service hides the fault it should catch.

## C2. The worker dropped its Redis connection every few seconds

- **Task:** localhost demo, 2026-12-26
- **Problem:** `redis.exceptions.TimeoutError: Timeout reading from redis:6379` in the worker log while idle.
- **Why it was hard:** work still got done, so nothing looked wrong. A job delivered at the moment of the timeout would
  have waited 10 minutes to be claimed again.
- **What we tried:** printing the connection's defaults, which showed `socket_timeout` is 5 seconds in this redis-py.
- **Resolution:** the worker waits up to 5 seconds inside one read, the same moment the client gives up. Its client now
  waits 30 seconds (`redis_for_worker`), with a test that keeps it longer than the read.
- **Lesson:** a blocking call needs a client timeout longer than the time it is allowed to block.

## C3. Jobs queued before the worker's first start were skipped

- **Task:** localhost demo, 2026-12-26
- **Problem:** found while reading the consumer for C2: its group was created at `$`, meaning "only new messages". On a
  fresh install, jobs queued before the worker first connected would never run, and the seed could wait forever.
- **Why it was hard:** in development the worker had always started once before, so the group already existed.
- **What we tried:** a test that queues a job first and starts the worker second.
- **Resolution:** the group starts at `0`. An existing group keeps its place, and jobs are safe to receive twice.
- **Lesson:** test the empty first start; it happens once per server and never in development.

## C4. After the terms changed, chat's recorded answer became a wrong answer

- **Task:** localhost demo, 2026-12-26
- **Problem:** with Gold's new terms published, "Which card for dinner at Starbucks?" said only "In this demo I answer
  from recorded replies only". The recording says ₹80.00; the engine now says ₹40.00.
- **Why it was hard:** the check did its job and blocked ₹80.00. It then asked the model to rewrite, and the mock
  answered that request with the default recording, which has no figures and so passed.
- **What we tried:** asking all four recorded questions again after the change, which is how it was found.
- **Resolution:** `fixtures/llm/chat/rewrite.json` matches the rewrite request and has no answer, so the turn ends in the
  answer built from the engine's figures: ₹40.00 against ₹15.00. A test keeps it.
- **Lesson:** recorded answers go stale when the data moves; test them after a change, not only before it.
