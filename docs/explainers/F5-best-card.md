# F5 Best card for a purchase: how it works

F5 answers "which of my cards should I use here?" without any model call. The user types a shop and an amount; core-api works out the category, rebuilds each card's cap and milestone counters from the spends the user recorded, runs the rewards engine once per card, and ranks the cards by rupee value. Decisions: [`docs/decisions/F5-best-card.md`](../decisions/F5-best-card.md). Challenges: [`docs/challenges/F5-best-card.md`](../challenges/F5-best-card.md).

## Bundles

| Bundle | Roadmap story | Code |
| --- | --- | --- |
| A. Merchant to category | F5-S1 | `recommend/MerchantDictionary`, `MerchantCategoriser`, `MerchantAdminController`, `merchants/dictionary.json`, table `merchant_category` |
| B. Counters from my spends | F5-S3 | `recommend/PeriodWindows`, `PeriodStates`, `SpendService`, table `spend` |
| C. Ranked answer | F5-S2 | `recommend/RecommendService`, `RecommendController`, `Rupees` |
| D. Ask screen | F5-S1, S2 | `web/src/app/(app)/ask/*`, `web/src/lib/recommend.ts` |
| E. Categorisation eval | F5-S4 | `evals/categorisation/`, `CategorisationEvalTest` |

## Big picture

```mermaid
sequenceDiagram
  participant U as Browser (/ask)
  participant W as Next.js server action
  participant C as core-api RecommendService
  participant M as MerchantCategoriser
  participant P as PeriodStates
  participant E as RewardsEngine
  U->>W: shop, amount, paid how, category?
  W->>C: POST /api/v1/me/recommend (bearer = user's access token)
  C->>M: categorise("STARBUCKS COFFEE MUMBAI")
  M-->>C: starbucks, dining, source dictionary
  loop each wallet card with published rules
    C->>P: replay(rules, spends of this card, date)
    P->>E: evaluate each recorded spend, resetting counters at period starts
    P-->>C: PeriodState for today
    C->>E: evaluate(rules, this purchase, state)
    E-->>C: earned, value per redemption, caps hit, steps
  end
  C-->>W: ranked cards, less_than_best, reason, sources, assumptions
  W-->>U: hero figure, ledger rows, proof sheet
```

## A. Merchant to category

`MerchantDictionary.normalise` lower-cases the text, turns "&" into "and" and "+" into "plus", drops apostrophes and turns every other symbol into a space:

```java
String s = text.toLowerCase(Locale.ROOT).replace("&", " and ").replace("+", " plus ")
        .replaceAll("['’`]", "").replaceAll("[^a-z0-9]+", " ").strip();
```

Aliases are indexed by their first word, longest first. `find` walks the words of the text and keeps the longest alias that appears as whole consecutive words, so "TATA 1MG ORDER" is Tata 1mg, not Tata, and "GRANOLA" never matches "ola". `MerchantCategoriser.categorise` then checks `merchant_category` for that key; an admin's (or later a model's) answer wins over the dictionary. If the dictionary has no match, the table is checked by the typed text's own key ("sharma-sweets-karol-bagh"); if that is empty too the category is `null` and the answer says `needs_category: true`.

## B. Counters from my spends

`spend` holds purchases the user says they made ("I paid with this card"): amount, category, merchant key (never the raw text), channel, foreign currency, date. Every query filters by `user_id`; a spend on someone else's wallet card is "not found".

`PeriodWindows.start(period, date)` gives the first day of the period containing a date. With statement day 15: 15 Mar belongs to the cycle starting 16 Feb, 16 Mar starts a new one. With statement day 31 the February statement is the 28th.

`PeriodStates.replay` keeps, for each cap key and milestone key, the start of its current period. Before each spend and at the asked date it compares the new start with the old one and empties the counter when they differ; the statement cycle's eligible spend (for floor-on-cycle-total rounding) is reset the same way. Then it lets the engine itself apply the spend:

```java
for (Purchase spend : spends) {
    if (spend.date().isAfter(at)) continue;
    state = roller.roll(state, spend.date());
    state = engine.evaluate(rules, spend, state).newState();
}
state = roller.roll(state, at);
```

## C. Ranked answer

For each wallet card `RecommendService` finds the published rule set (none means an `unverified` row with no figure), replays its spends, evaluates the purchase, and picks the value to show: the preferred redemption type, else cashback or statement credit, else the first listed. Cards are sorted by value, then "no cap hit" first, then name. `less_than_best` is computed here so the UI never subtracts. Sources are the stored bank sentences for every rule the engine used (applied rules, caps hit, milestones reached and the redemption). Assumptions say what was guessed: statement day not set, how many spends this cycle counted, card year from January, welcome milestones without a start date, and which redemption was used.

## D. Ask screen

`AskForm` collects the purchase and calls the `ask` server action, which calls core with the user's token. The answer shows "Use Demo Bank Gold", the value as the hero figure with a dotted proof mark, "400 pts as statement credit" under it, the reason line, the category's source, and "I paid with Demo Bank Gold" (server action `paidWith` posts to `/api/v1/me/spends`). Other cards are ledger rows with their own proof marks and "₹65.00 less". The proof sheet lists the engine's steps with their point changes, the bank's sentences with site and date, the assumptions, and a link to the card page to report a problem.

## E. Categorisation eval

`CategorisationEvalTest` reads 347 rows from `evals/categorisation/labels.jsonl` (311 known merchants in statement-style text, 30 local shops that must stay unknown, 6 trap rows), writes `results/latest.json` and fails the build if coverage of known rows falls below 98% or any category is wrong. First run: 311 of 311 known found, 0 wrong, 36 of 36 unknown and trap rows left unknown. The known rows come from the dictionary itself, so this measures matching on noisy text, not whether the categories are right (see the eval README).

## Worked example (from `RecommendIT`)

Asha holds Demo Bank Gold (the reviewed fixture: 4 points per ₹150, dining 10x with 2,500 bonus points a statement cycle, ₹0.20 a point as statement credit) and Demo Cashback (1 point per ₹100, ₹1 a point).

1. "STARBUCKS COFFEE MUMBAI", ₹1,500, in a shop: dictionary says Starbucks, dining. Gold: base 40 + bonus 360 = 400 points = ₹80.00. Cashback: 15 points = ₹15.00. Reason: "Demo Bank Gold earns ₹80.00 here, ₹65.00 more than your Demo Cashback."
2. Asha records seven ₹1,500 dining spends on Gold. Replay: 6 x 360 = 2,160 bonus, the 7th adds only 340 (cap 2,500). Asking again: Gold earns 40 points (₹8.00) with `caps_hit: [dining-cap]`; Cashback wins by ₹7.00.
3. She deletes one spend: the cap has 340 left, Gold earns 380 points and wins again. No stored total had to be fixed.

The roadmap's own example (schema example with dining 5x: 200 points, ₹40.00) is checked in `RecommendReasonTest.roadmapExampleGoldBeatsCashbackOnDining`.

## How it is tested

- `MerchantDictionaryTest` (5): loading, normalising, whole-word matching, longest alias, duplicate aliases refused.
- `PeriodWindowsTest` (4) and `PeriodStatesTest` (3): cycle boundaries including day 31 in February, quarter and card year, a cap filling within a cycle and emptying in the next, future spends ignored.
- `RecommendReasonTest` (3): Indian rupee grouping, redemption choice, the roadmap example.
- `RecommendIT` (5, real Postgres and Redis): the worked example, the cap flipping the winner, unknown merchants and the admin override, excluded categories and unverified cards, privacy and validation of spends.
- `CategorisationEvalTest` (1): the eval gate.
- Web: `recommend.test.ts` (3) and `e2e/ask.spec.ts` (3) against the mock core; screenshots in `docs/screenshots/f5/`.

## Questions to be ready for

- Why replay spends instead of storing counters? (D4: one source of truth for cap logic, nothing to fix on delete or rule change.)
- How do you stop "ola" matching "granola"? (Whole-word alias matching, plus trap rows in the eval.)
- What happens for a shop you have never seen? (The user picks a category; an admin can fix it for everyone; a model step comes with the budget guard.)
- Why is the default value the statement credit, not the best redemption? (D6: partner portals need a booking and cap how much they cover.)
- Where could the number be wrong? (Statement day or anniversary not set, spends not recorded; every one of these is shown as an assumption next to the figure.)

## Local revision

The recommendation reads published rules in a single batch by distinct product ID. Spend replay, caps and evidence remain independent for each wallet entry.

See the [decisions](../decisions/F3-local-quality.md) and [verification notes](../challenges/F3-local-quality.md).
