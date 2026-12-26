# F10 Points expiry reminders: challenges

### C1. The "cashback" example card earns points

- **Task:** F10 engine valuation tests, 2026-12-17
- **Problem:** the test for "a cashback card holds no points" used the `demo-cashback.json` example and would not have thrown: that card's `reward_unit` is `points` (1 point per ₹100, redeemed as cashback at ₹1 a point).
- **Why it was hard:** the file name and the redemption type both say cashback; only `reward_unit` decides how the engine counts.
- **What we tried:** read the schema examples before running the test.
- **Resolution:** the test uses `demo-percent-back.json`, whose `reward_unit` is `cashback`. The service checks `reward_unit`, never the name or the redemption type.
- **Lesson:** a card's unit is a field, not a name; test against the field.

### C2. Two alerts on the page when one was expected

- **Task:** F10 browser tests, 2026-12-17
- **Problem:** `getByRole("alert")` matched two elements after a refused lot.
- **Why it was hard:** only one alert is drawn; the second is Next.js's hidden route announcer.
- **What we tried:** read the error context snapshot.
- **Resolution:** the test filters the alert by its text, as the wallet tests already do.
- **Lesson:** in a Next.js app, scope role queries by name or text.
