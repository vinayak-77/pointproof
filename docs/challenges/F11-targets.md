# F11 Milestone and fee waiver tracker: challenges

### C1. One point short in the expected value

- **Task:** F11 integration test for "worth it?", 2026-12-20
- **Problem:** the test expected ₹50,000 of dining on Demo Bank Gold to earn ₹1,766.60 (1,333 points plus the ₹1,500 voucher); the engine said ₹1,766.40.
- **Why it was hard:** "4 points per ₹150" reads like a rate (50,000 x 4 / 150 = 1,333.3); the engine, following the schema, counts whole blocks of ₹150 (333 blocks x 4 = 1,332).
- **What we tried:** checked the engine's `points_per_amount` code and the F1 tests instead of changing the engine.
- **Resolution:** the test's hand-worked figures were wrong, not the engine; they now say "4 per full ₹150" (1,332 points, ₹266.40).
- **Lesson:** work expected values the way the rule is written, not the way the sentence sounds.

### C2. "10000 bonus points" in the screenshots

- **Task:** F11 screenshots, 2026-12-20
- **Problem:** the reward line read "Gets 10000 bonus points", without Indian grouping, while every other figure was grouped.
- **Why it was hard:** the text comes from F8's milestone alert helper, written before F10 added a grouping helper; tests did not cover a bonus over 999.
- **What we tried:** read the screenshots before opening the PR.
- **Resolution:** `MilestoneAlerts.reward` now uses `Numbers.group` ("10,000 bonus points"), which fixes the F8 alert text too.
- **Lesson:** look at screenshots, not only test results; formatting bugs hide in text that tests compare loosely.
