# F5 Best card for a purchase: decisions

Written while building F5 on 2026-12-17, on `main` after F2, F4 and F3 merged. Every decision was made by Claude and is open for Vinayak's review.

## Open assumptions (answer these first)

1. **No model call for unknown merchants yet (D3).** The roadmap asks for "one cheap-model call" after the dictionary. It is left out until the R1 budget guard exists; an unknown shop makes the user pick a category.
2. **Default redemption without a preference is the cash-like one (D6),** not the highest-valued one.
3. **Ties go to the card that did not hit a cap, then by name (D7),** not by exact cap headroom.
4. **Merchant categories in the dictionary were written by Claude (D2).** Spot-check the 50 you use most.

## Conventions followed

- `core-api` owns the new tables (`V4__best_card.sql`). The engine module is unchanged: F5 only calls it.
- No model is called anywhere in F5, so it costs nothing to run.
- Ledger tokens only; screenshots in `docs/screenshots/f5/` (360 and 1280, light and dark, six states).

### D1. The recommendation lives under `/api/v1/me/recommend`, not `/api/v1/recommend`

- **Area:** backend, security
- **Decision:** `POST /api/v1/me/recommend` (ROLE_USER). Spends are `GET/POST /api/v1/me/spends` and `DELETE /api/v1/me/spends/{id}`.
- **Why:** the answer depends on the signed-in user's wallet and spends. Under `/api/v1/me/**` the existing security rule (ROLE_USER) covers it with no new matcher, and the path says it is personal.
- **Alternatives considered:**
  1. `/api/v1/recommend` as in the roadmap. Not chosen: needs its own security rule and reads as a public endpoint.
  2. `GET` with query parameters. Not chosen: a merchant typed by the user would land in access logs; a body does not.
- **Revisit if:** an anonymous "try it" mode is wanted on the public card pages.

### D2. A curated dictionary of 310 Indian merchants in a JSON resource

- **Area:** backend, data
- **Decision:** `core-api/app/src/main/resources/merchants/dictionary.json`: name, `merchant_norm`, category, aliases. Text is normalised (lower case, "&" to "and", "+" to "plus", apostrophes dropped, other symbols to spaces) and aliases are matched as whole words; the longest alias wins. Loading refuses an alias shared by two merchants.
- **Why:** answers "Swiggy" or "SWIGGY*BANGALORE" with no model call and no database round trip; reviewed by pull request like code.
- **Alternatives considered:**
  1. Seed the `merchant_category` table with a migration. Not chosen: every edit would need a new migration.
  2. Substring matching. Not chosen: "ola" would match "granola" and "cola" (the eval has trap rows for this).
  3. Fuzzy matching (edit distance). Not chosen: "vi" and "pvr" style short names give false hits; precision matters more than recall because a wrong category gives a wrong card.
- **Trade-off accepted:** a statement line with a joined name the dictionary lacks ("WWW.SOMESHOP.COM") is unknown.
- **Assumptions to confirm:** categories were written by Claude from general knowledge; Vinayak to spot-check.

### D3. Unknown merchants ask the user; no model call yet

- **Area:** AI, budget
- **Decision:** after the dictionary and the `merchant_category` table, an unknown merchant returns `needs_category: true` with no figures, and the screen asks for a category. Admins can set a category with `PUT /admin/merchants/{merchant_norm}`; it is stored with source `admin` and wins over the dictionary.
- **Why:** Vinayak's rule is to build nothing that spends money without his go-ahead, and the chat budget guard (R1) does not exist yet. The table already has `source in (dictionary, llm, admin)`, so the model step drops in later.
- **Alternatives considered:**
  1. Call Haiku for unknown merchants now. Not chosen: spends money with no budget guard.
  2. Guess "other". Not chosen: "other" earns base rate on most cards, so the answer would look confident and be wrong.
- **Revisit if:** R1 adds the budget guard; then the model's answer is cached by `merchant_norm`.

### D4. Period state is rebuilt by replaying recorded spends

- **Area:** backend, engine
- **Decision:** `PeriodStates.replay` runs each recorded spend of a wallet card (last 400 days, oldest first) through the same engine, resetting each cap and milestone counter when its period rolls over (`PeriodWindows`), then once more at the asked date.
- **Why:** the engine already knows exactly how a spend uses a cap (bonus only, total, exclusions, floors). Replaying reuses that logic instead of copying it, and a deleted spend, a changed statement day or a new rule version is always reflected.
- **Alternatives considered:**
  1. Store running counters per card and period. Not chosen: must be corrected on every delete, settings change and rule change.
  2. Ask the user how much of each cap is used. Not chosen: nobody knows that.
- **Trade-off accepted:** cost grows with spends recorded; at a few hundred a year per card it is negligible.
- **Revisit if:** statements (F7) import thousands of rows per user; then cache the replay per card and cycle.

### D5. Period boundaries

- **Area:** backend
- **Decision:** statement cycle starts the day after the statement day (a day past the month's end means the last day); no statement day means calendar month. Card year starts at the anniversary month; none means calendar year. Card-setup windows never reset; the engine checks the window from the open date, taken as the 1st of the anniversary month and year.
- **Why:** this is how Indian card statements work, and the fallbacks are the simplest honest guess. Each fallback is shown to the user as an assumption.
- **Alternatives considered:**
  1. Refuse to answer until the statement day is set. Not chosen: most users will not set it first.
  2. Ask for the exact card open date. Not chosen: F3 stores month and year only, and people rarely know the day.

### D6. Which redemption value is shown

- **Area:** backend, product
- **Decision:** the wallet card's preferred redemption type when the card has it; otherwise the first cash-like option (cashback or statement credit); otherwise the first listed. A cashback card uses the engine's `cashback` value.
- **Why:** partner portals often value points higher but cap how much of a booking they cover; showing that by default would overstate what most people get.
- **Alternatives considered:**
  1. Highest value. Not chosen: on Demo Bank Gold that is flights at ₹0.50 a point, which needs a booking.
  2. Show every redemption. Not chosen: no single figure to rank by.

### D7. Ranking and ties

- **Area:** backend
- **Decision:** sort by rupee value, then cards that hit no cap first, then card name. `less_than_best` is the winner's value minus each card's, computed on the server.
- **Why:** the UI never does reward arithmetic (pointproof-ui skill). "Hit a cap" is what the engine reports; exact headroom per card needs another engine pass.
- **Alternatives considered:** exact remaining headroom as in the roadmap. Not chosen for now; revisit when caps are shown on the wallet screen.

### D8. The reason line is a template

- **Area:** backend, AI rule
- **Decision:** "Demo Bank Gold earns ₹80.00 here, ₹65.00 more than your Demo Cashback." plus "Your X has reached a reward limit on this purchase." when the runner-up hit a cap. Rupees use Indian grouping with paise because two figures are compared.
- **Why:** CLAUDE.md: the LLM never produces a reward number. A template cannot invent one.
- **Alternatives considered:** a model-written sentence. Not chosen: cost, and a model could restate a figure wrongly.

### D9. Cards without published rules are listed with no figure

- **Area:** backend, frontend
- **Decision:** they come back in `unverified` with a reason and are shown as "Not verified" rows; a rule set that fails to parse is treated the same and logged.
- **Why:** the user sees the card was considered, and PointProof never shows a figure it cannot prove.
- **Alternatives considered:** hide them (confusing: "where is my card?"); estimate from the base rate (an unproven number).

### D10. The Ask screen

- **Area:** frontend
- **Decision:** one form (shop, amount, paid how, category override, foreign currency). The answer puts the winner's rupee value as the hero figure (a proof mark that opens a sheet with the engine's steps, the bank's sentences and the assumptions), the reason line, an "I paid with" button, and the other cards as ledger rows with "₹65.00 less" from core. The form uses `onSubmit`, not a form action, so React does not clear it after each answer; on phones the answer scrolls into view.
- **Why:** follows the skill's signature elements (proof mark, ledger rows) and keeps the purchase on screen for a second try.
- **Alternatives considered:**
  1. A chat box. Not chosen: that is F6 and needs a model.
  2. A result page at its own URL. Not chosen: the purchase would be in the URL and history.
