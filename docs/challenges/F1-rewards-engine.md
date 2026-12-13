# F1 Rewards engine: challenges

Tasks 5 to 10 append from C5.

### C1. Different banks write different rules, and the planned schema could not express them

- **Task:** Task 5 (F0-S4), before coding, 2026-12-13
- **Problem:** checking the planned schema against HDFC Regalia Gold and HSBC Live+ found 8 kinds of rule it could not express: bonuses at named merchants, merchants carved out of a bonus, percent cashback, caps on a category with no bonus, calendar quarters, a "first 90 days" window, voucher and membership milestones, milestone-only exclusions, a minimum transaction amount and international spends. Evidence is in `docs/superpowers/specs/2026-12-13-schema-real-card-check.md`.
- **Why it was hard:** adding the 8 fields would fix two cards, but every new bank would bring new fields, engine branches and migrations. Going fully generic (a formula language, or letting the LLM work rewards out) would break step-by-step explanations, make extraction less reliable and break the rule that the LLM never produces a reward number.
- **What we tried:** (1) patching the card-shaped schema with the missing fields; (2) an expression language such as JSON Logic or CEL; (3) a generic vocabulary built from what every card transaction carries.
- **Resolution:** option 3. Banks can only write rules about transaction facts (amount, merchant, category, date, channel, domestic or international) and totals over time, and can only pay points, cashback, vouchers or benefits. So every card is composed from four blocks: condition, earn, cap and milestone. Anything else goes in `not_modelled` as a quote and is never calculated. Found before any engine code existed, so the fix was a plan change, not a rewrite. See F1 D1 to D12.
- **Lesson:** validate a data model against real messy inputs before building on it, and look for the constraint that bounds the problem (here, what a card transaction can tell a bank) rather than modelling each case.

### C2. Two documents from the same bank disagree

- **Task:** Task 5 (F0-S4), 2026-12-13
- **Problem:** Regalia Gold's milestone T&C says "Minimum transaction value to be eligible for offer or reward points is Rs. 150", while the current reward terms give points per ₹200.
- **Why it was hard:** either could be the current rule, and guessing would put a wrong number in front of users.
- **What we tried:** picking the newer document; asking which one is right.
- **Resolution:** the schema stores the minimum as data with its source document, fetch date and quote, so the F2 reviewer decides from the documents and a later correction is just a new rule version. See F1 D11.
- **Lesson:** in financial data, keep provenance on every value; conflicts are normal and must be traceable, not silently resolved.

### C3. A rule the documents leave ambiguous

- **Task:** Task 5 (F0-S4), 2026-12-13
- **Problem:** Live+ pays 10% "up to INR1,200 a month" on some categories, but does not say whether those categories drop to 1.5% or to 0% after the cap.
- **Why it was hard:** both readings are plausible, and they change the best-card answer for heavy diners.
- **What we tried:** assuming 1.5%; leaving the cap out.
- **Resolution:** the schema expresses both (`bonus_only` keeps the base rate, `total` stops everything), and the choice is an open question for the F2 reviewer, answered from the services guide, not from memory.
- **Lesson:** design the model so an ambiguity becomes a data decision for a reviewer, not a code change.

### C4. Points and cashback do not share a unit

- **Task:** Task 5 (F0-S4), 2026-12-13
- **Problem:** Regalia Gold earns points; Live+ earns rupees, with caps written in rupees. The planned engine counted only points.
- **Why it was hard:** treating cashback as points worth ₹0.01 would show reviewers a ₹1,200 cap as 120,000 points, while a separate rupee path would double the cap and explanation maths.
- **What we tried:** cashback as points worth ₹0.01; BigDecimal rupees through the engine.
- **Resolution:** a `reward_unit` on the card. Cashback is written in rupees in the schema, and the engine counts whole units (points or paise), so both share one set of integer maths. See F1 D4.
- **Lesson:** separate how data is written for humans from how it is computed; a single internal unit keeps the maths and the invariants simple.

### C5. The health test reported a missing image when Docker itself was not running

- **Task:** Task 10 (F1), 2026-12-13
- **Problem:** `./gradlew test` failed in `:app` with `HealthEndpointIT > initializationError` and `ContainerFetchException: Can't get Docker image: RemoteDockerImage(imageName=pgvector/pgvector:pg19 ...)`. Because `:app` failed first, Gradle stopped before running the engine tests, and the engine results folder still held a stale result from a deleted probe test, which made the run look as if most tests had vanished.
- **Why it was hard:** the top-level message points at the image (a pull, a tag, or the pg19 choice from F0 D19), which is the wrong place to look. The real cause was three `Caused by` lines further down: `Could not find a valid Docker environment`, `dial unix /Users/vinayakarora/.docker/run/docker.sock: connect: no such file or directory`. Docker Desktop was simply not running.
- **What we tried:** `docker info` (it printed the client section only, which looked as if Docker were fine); then reading every `Caused by` line in the JUnit XML, which named the missing socket.
- **Resolution:** started Docker Desktop (`open -a Docker`, ready in about 4 seconds), deleted the stale test results, and re-ran: 78 core-api tests and 1 ai-service test passed. No code change.
- **Lesson:** read the deepest `Caused by` first; Testcontainers wraps "no Docker" as an image error. And clear old test reports before counting results, or a partial run can look complete.
