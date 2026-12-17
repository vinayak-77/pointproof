# Merchant categorisation eval (F5)

Checks the curated merchant dictionary (`core-api/app/src/main/resources/merchants/dictionary.json`) against
statement-style text. Runs on every `./gradlew test` as `CategorisationEvalTest`. No model is called and it costs nothing.

`labels.jsonl` has one row per line: `text`, the true `category`, `kind` and a `note`.

| kind | rows | what must happen |
| --- | --- | --- |
| known | 311 | the merchant is found with the right category |
| unknown | 30 | a local shop the dictionary does not hold: left unknown, so the app asks the user |
| trap | 6 | a short alias hidden inside a longer word ("GRANOLA" holds "ola"): not matched |

`results/latest.json` is rewritten by each run. Gate (first run, 17 Dec 2026): known coverage at least 98%, zero wrong
categories. Raise the gate as the dictionary grows; never lower it.

**Honest limits.** The labels were written by Claude, not by a person, and the 311 known rows were made from the
dictionary's own aliases with statement-style noise (city names, POS and UPI prefixes, order numbers, web addresses).
So the known score shows that matching survives noisy text, not that the dictionary's categories are right. Vinayak
should spot-check the categories of the 50 most used merchants, and real statement lines should replace generated
rows once F7 (statement upload) exists.
