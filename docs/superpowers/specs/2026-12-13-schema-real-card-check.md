# Reward rule schema: check against two real cards

**Date:** 2026-12-13. **Done by:** Claude, reviewed by Vinayak in the project thread.
**Purpose:** before the engine is built (F1), confirm that the reward rule schema can express the real reward terms of the two cards Vinayak holds. Quotes are copied from the banks' own pages and PDFs, fetched on 2026-12-13. Nothing here goes into the test fixtures, which stay fictional.

**Result:** the first schema (category multipliers only, points only, three periods, points-only milestones) could not express 8 kinds of rule. Schema v2 replaces it with four generic building blocks (condition, earn, cap, milestone). Every reward rule below now either fits or is deliberately out of scope. See `docs/decisions/F1-rewards-engine.md` D1 to D12 for the design.

## Sources

| Card | Document | URL |
| --- | --- | --- |
| HDFC Regalia Gold | Card page | https://www.hdfc.bank.in/credit-cards/regalia-gold-credit-card |
| HDFC Regalia Gold | Reward points T&C | https://www.hdfc.bank.in/content/dam/hdfcbankpws/in/en/personal-banking/discover-products/cards/credit-cards/regalia-gold-credit-card/pdfs/regalia-gold-credit-card-reward-points-t-and-cs.pdf |
| HDFC Regalia Gold | Product feature change notice | https://www.hdfc.bank.in/content/dam/hdfcbankpws/in/en/pdf/common/Credit-Cards/Regalia-Gold-Product-feature-change.pdf |
| HDFC Regalia Gold | Milestone and offers T&C (uploaded by Vinayak) | project upload |
| HSBC Live+ | Card page | https://www.hsbc.bank.in/credit-cards/products/live-plus/ |
| HSBC Live+ | Credit card services guide | https://www.hsbc.bank.in/content/dam/hsbc/in/documents/credit-cards/live-plus-credit-card-services-guide.pdf |

## Rule by rule

| Card | Quoted rule | Block in schema v2 | Fit before v2 |
| --- | --- | --- | --- |
| Regalia Gold | "5 Reward Points per ₹200 on eligible spends" | `earn` points_per_amount, `floor_per_txn` | Yes |
| Regalia Gold | "5X Reward Points is applicable on spends at select merchants – Myntra, Nykaa, Reliance Digital, Marks & Spencer." | accelerator, `when.merchants`, multiplier 5 | No (categories only) |
| Regalia Gold | "5X Reward points … capped at 5000 RP per month across all brands combined" | cap linked to the accelerator, `calendar_month`, `bonus_only` | Yes |
| Regalia Gold | "Reward points earned on grocery transaction will be capped at 2000 RP per calendar month" | cap with its own `when.categories`, no accelerator | No (caps were linked or global only) |
| Regalia Gold | "The maximum reward points that can be earned in a statement cycle for Regalia Gold is 50,000." | global cap, `statement_cycle`, `total` | Yes |
| Regalia Gold | "Reward points will not be accrued for fuel transactions", rent, property management and government transactions | exclusion, `when.categories` | Yes, once the categories are added |
| Regalia Gold | "EMI transactions are not included in milestone spends" | exclusion with `excludes_from: ["milestones"]` | No (exclusions removed spend from everything) |
| Regalia Gold | "net retail spends of Rs. 1,50,000 in a calendar quarter" for a ₹1,500 voucher | milestone, `calendar_quarter`, voucher reward | No (no quarter, points-only rewards) |
| Regalia Gold | "Rs. 5,000 worth flight vouchers on spends of Rs. 5 lakh and Rs. 7.5 lakh" | two milestones, `card_year`, voucher rewards | Half (period fitted, reward did not) |
| Regalia Gold | "net retail spends of Rs 1 lakh within first 90 days of card issuance" for memberships | milestone, `card_setup_window`, `window_days` 90, benefit reward | No |
| Regalia Gold | "3 Lounge visits within India per calendar quarter on spends of ₹60,000 or more in the preceding calendar quarter" | milestone, `calendar_quarter`, benefit reward (the unlocked visits are used next quarter; tracked by F11, not the engine) | No |
| Regalia Gold | "Minimum transaction value to be eligible for offer or reward points is Rs. 150" | `earn.min_txn_amount` | No |
| Regalia Gold | "Reward points are valid only for 2 years from the date of accumulation." | `points_validity_months` 24 | No |
| Regalia Gold | "Redeem upto maximum of 70% on the travel bookings (Flights, hotels and experiences) using Reward Points." | redemption `max_share_of_booking` 0.7 | No |
| Regalia Gold | "Redemption of Reward Points for flights & hotel bookings on Smartbuy portal will be capped at 50,000 Reward Points per calendar month." | redemption `max_points_per_month` | No |
| Regalia Gold | Annual fee ₹2,500, "Fee waiver on annual spends of ₹ 4,00,000" | `fees` | Yes |
| Live+ | "10% accelerated cashback, up to INR1,200 a month, on all dining, food delivery, grocery, shopping" | `reward_unit: cashback`; accelerator `percent` 10 with `when.categories`; linked cap ₹1,200 `calendar_month` | No (no percent rate, no rupee caps) |
| Live+ | 1.5% cashback on other spends | `earn` percent 1.5 | No |
| Live+ | "Excluding shopping spends with Amazon, Flipkart and Myntra, which will earn 1.5% cashback instead." | accelerator `when.not.merchants` (falls back to base) | No |
| Live+ | "From 26 July 2026, 1.5% cashback will no longer be earned on international spends." | exclusion `when.international: true`, `excludes_from: ["earn"]`; `Purchase.international` | No |
| Live+ | Annual fee ₹999, waived above ₹2,00,000 | `fees` | Yes |

Live+ also says cashback "will be credited solely on the MCC categorisation". That is why categories come from the merchant category catalogue (F2), and why MCC codes may be added to conditions later as one new field.

## Deliberately out of scope

Stored in `not_modelled` with their quote when a card's rule set is extracted, never calculated:

- SmartBuy "up to 10X" and other portal offers (they change monthly).
- Time-limited offers and launch offers.
- Lounge access rules, Boarding Edge and the Global Value Program.
- Refunds and reversals: the statements feature (F7) replays them as negative purchases.
- Wallet-paid purchases, card upgrades and the timing of when points post.

## Open questions for F2 (answered from documents, not memory)

1. **Live+ after the ₹1,200 cap:** does dining drop to 1.5% or to 0%? The page does not say. Schema v2 can express both (`bonus_only` keeps the base rate; `total` stops all cashback). The F2 reviewer decides from the services guide.
2. **Regalia Gold minimum transaction:** the milestone T&C says Rs. 150, while points accrue per ₹200. Whichever applies is data, stored with its source document and date.
3. **Live+ "shopping":** the 10% list includes shopping while three merchants are carved out. The merchant catalogue must normalise those merchants to stable keys for `when.not.merchants` to work.
