# Localhost interview demo: decisions

Written 2026-12-26, stacked on F6 (PR #25). Vinayak asked for a version that costs nothing, to show in interviews;
localhost is enough and no public link is needed. Paid services wait for the full launch. D1 to D6 were made by Claude
and are open for his review.

## Open assumptions (answer these first)

1. **The demo shows only fictional Demo Bank cards.** Real cards need the paid extraction run and a person's review, so
   none can appear yet.
2. **Chat uses `qwen3:8b` through Ollama** when it is installed, and recorded answers when it is not (D2).
3. **The seed approves the demo rules itself**, under the reviewer name `demo-seed` (D4).

### D1. A separate Docker Compose stack behind one script

- **Area:** infra
- **Decision:** `infra/demo/docker-compose.yml` runs the web app, core-api, ai-service, worker, Postgres, Redis and the
  object store. `demo.sh` starts it, makes random secrets on first run and fills in the data. Only the web app has a
  port, on 127.0.0.1.
- **Why:** one command works the same every time, and the only tool needed is Docker, which development already uses.
  Its own name and volumes mean a rehearsal never touches development data.
- **Alternatives considered:**
  1. Start each service from its folder (`gradlew`, `uv`, `npm`). Not chosen: four terminals and three toolchains to
     get right in front of an interviewer.
  2. A free cloud server. Not chosen: Vinayak said localhost is enough, and a free server can be reclaimed or asleep on
     the day.
  3. Add the app services to `infra/docker-compose.yml`. Not chosen: development needs only the three stores there, and
     a demo reset would wipe development data.
- **Revisit if:** R1-S1 (deploy) is built; it can start from these Dockerfiles.

### D2. `LLM_MODE=local`: a free model answers chat only

- **Area:** AI
- **Decision:** a third mode sends chat turns to Ollama's Claude-compatible endpoint with the same SDK, tools and
  grounding check. Extraction, statements and change labels keep recorded answers. Calls are logged as
  `local/<model>` at $0. The real API key is never sent to it.
- **Why:** chat is the part an interviewer will type into freely, and recorded answers only know a few questions. It
  needs tool calling, which Ollama offers. The other three need structured output, which that endpoint does not
  document. A small model makes more mistakes, and the grounding check is what stops a wrong number.
- **Alternatives considered:**
  1. Recorded answers only. Kept as the fallback; not chosen alone because a free question gets no useful answer.
  2. A hosted free tier such as Gemini's. Not chosen: a second provider's API to support, rate limits on the day, and
     free-tier content may be used to improve the provider's products.
  3. Live Claude calls. Not chosen: they cost money.
- **Revisit if:** the demo Mac is too slow for the model, or the full launch turns on `LLM_MODE=live`.

### D3. A fixed sign-in code for one address, off unless both settings are present

- **Area:** backend, frontend
- **Decision:** `DEMO_LOGIN_EMAIL` and `DEMO_LOGIN_CODE` make that one address always get that code. It is still stored
  hashed, expires and works once per request. Setting only one stops core-api from starting, and it logs a warning when
  on. The sign-in page shows the address and code when they are set.
- **Why:** no email is sent for free, and reading a code from a log in front of someone looks broken. Everything after
  the code is the real sign-in.
- **Alternatives considered:**
  1. A "continue as demo user" button that skips the code. Not chosen: a second way in is a security hole if it ever
     reaches a server, and it hides the real flow.
  2. A local mail catcher such as Mailpit. Not chosen: one more service and a second tab to explain.
- **Revisit if:** an email provider is chosen.

### D4. The seed uses the product's own HTTP endpoints

- **Area:** backend, AI
- **Decision:** `app/demo/seed.py` registers cards, waits for the worker, approves, publishes, signs in and records
  purchases through the public, admin and user endpoints. It never writes to the database. Golden examples are written
  by hand. The reviewer is `demo-seed`.
- **Why:** the data is exactly what the product would hold, with quotes, versions, terms passages and notifications,
  and every start is an end-to-end test of the whole system.
- **Alternatives considered:**
  1. SQL inserts or a database dump. Not chosen: it breaks on each migration, and rules would have no sources.
  2. A demo-only Java class inside core-api. Not chosen: demo code would ship in the real service.
- **Revisit if:** seeding takes long enough to matter (it takes a few seconds now).

### D5. Demo Bank's website is a folder, with a switch for changed terms

- **Area:** AI
- **Decision:** with `DEMO_BANK=true` the worker reads pages of `www.demo-bank.example` from files; every other host
  still uses the real fetcher. A Redis key set by `demo.sh change-terms` serves the later Gold page. In the demo,
  core-api's list of allowed banks is replaced by that one fictional domain.
- **Why:** the strongest thing to show is the radar: a bank worsens its terms, the change is found, reviewed and turned
  into rupees a year. That has to happen live, through the real pipeline.
- **Alternatives considered:**
  1. Serve the pages from a small web server. Not chosen: the fetcher requires https on a real host, so its safety
     rules would need loosening.
  2. Seed the change already published. Not chosen: there would be nothing to show happening.
- **Revisit if:** real cards are published; then the demo can add one.

### D6. `LOCAL_HTTP=true` allows session cookies on plain http

- **Area:** frontend
- **Decision:** production builds keep https-only cookies unless `LOCAL_HTTP=true`, which only the demo sets.
- **Why:** Safari drops https-only cookies on `http://localhost`, so sign-in would fail without a message.
- **Alternatives considered:**
  1. Tell people to use Chrome. Not chosen: easy to forget at the worst moment.
  2. A local certificate. Not chosen: it needs a trusted root installed on the Mac.
- **Revisit if:** the demo is ever served over https.
