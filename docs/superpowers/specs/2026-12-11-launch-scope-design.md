# Launch scope and build approach

Date: 2026-12-11 · Decided by Vinayak in the project thread · Technical design: [`docs/design/solution-design.md`](../../design/solution-design.md)

## Intent

PointProof is an applied-AI portfolio project that real people in India can use. It must hold up as a product, not a demo: one public launch in **mid-March 2027** with a complete set of features, because single features on their own mean little to a user.

## What we learned from validating the idea (2026-12-11)

- **Table stakes now:** an AI chat, missed-rewards reports, best card per category and points expiry alerts. Tribe Money, CheQ (Wisor), SaveSage (Savvy) and PointsFly (AIRA) all have them. We must have these, but they will not make anyone switch.
- **Open space, where PointProof competes:**
  1. Devaluations. 2026 had a wave of them, and disclosures are scattered. Nobody tells a user "this change costs *you* ₹X a year".
  2. Proof. Competitor chats answer without sources. Every PointProof figure quotes the bank's own clause, with a date.
  3. Privacy. Tribe Money reads your Gmail. PointProof never needs inbox, SMS or bank access.
  4. Decisions at the moments that cost money: before a renewal fee, near a milestone.

## Scope

**In for the public launch (mid-March 2027):**

| # | Feature | New since 2026-12-09? |
| --- | --- | --- |
| 1 | Card knowledge pipeline with human review and versioned, cited rules | |
| 2 | Rewards engine (base, multipliers, caps, exclusions, milestones, fees) | |
| 3 | Sign-in and wallet (cards held, statement day, card anniversary) | Anniversary and statement day added |
| 4 | Public card pages: every rule with its quoted source and date | |
| 5 | Best card for a purchase (quick form, no LLM) | |
| 6 | Chat assistant with tools, cited answers and a grounding check | |
| 7 | Statement upload, masking, categorisation, missed-rewards report | |
| 8 | In-app notifications tab (the only alert channel at launch) | Replaces email and Telegram |
| 9 | Devaluation radar with personal ₹ impact | |
| 10 | Public card change history (dated log of term changes) | **New** |
| 11 | Points expiry reminders | |
| 12 | Milestone and fee waiver tracker | **New** |
| 13 | New card advisor | |
| 14 | Keep, downgrade or cancel verdict before each renewal fee | **New** |
| 15 | Platform: evals, LLM call log and cost guard, tracing, rate limits, account deletion | |

**After launch (ordered by user feedback):** Hindi answers, email alerts, reward check (credited points against expected), native iOS and Android apps, phone push notifications.

**Dropped:** Telegram bot. A good mobile-first web UI does everything it would.

**Unchanged constraints:** about $10 a month for LLM plus hosting; 15+ hours a week; 30 cards from 9 issuers at launch, 15 for the private beta; Java core plus Python AI service; the LLM never produces a reward number.

## Approaches considered for the build order

| Approach | Trade-off | Decision |
| --- | --- | --- |
| Layer by layer (all data, then all AI, then all UI) | Nothing works end to end until about week 8; problems surface late | Rejected |
| **Feature by feature, end to end (vertical slices)** | Each feature works through engine, API, AI and screen before the next starts; the product is usable from week 5; risky AI work is scheduled early | **Chosen** |
| Riskiest first | Surfaces extraction and parsing risk early, but weeks of demos rather than a product | Rejected; its benefit is kept by putting extraction second in the order |

Features are still built one at a time and all ship together at launch. A private beta in week 6 gives early feedback from invited testers without a public release.

## Left to the builder

Exact UI layout, library choices within the agreed stack, email provider (now post-launch), and the hosting provider (decide by week 6).
