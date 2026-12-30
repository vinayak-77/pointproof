# PointProof

**Which credit card should I use, and what am I missing?** PointProof answers with numbers you can check.

PointProof is a credit card rewards assistant for India. Every reward figure links to the bank's own terms and the date they were read. An LLM reads bank documents and statements; a plain rules engine does all the reward maths, so the model never invents a number. A background service watches bank terms for changes (devaluations) and tells each user what a change costs them in rupees.

> Status: features F0 to F12 are built and run on one computer with real bank terms. No public server yet. Not financial advice.

## See it running, for free

`./pointproof.sh start` runs the whole app on your computer: terms fetched from HDFC's and HSBC's own sites, a free AI model
on your machine, your own sign-in and statements. It needs Docker and [Ollama](https://ollama.com/download), no API key and no
payment. Guide: [`docs/run-it.md`](docs/run-it.md). What to test:
[`docs/demo/test-checklist-real.md`](docs/demo/test-checklist-real.md).

## Why another rewards app

"Best card for each purchase" already exists in India (Tribe Money, CheQ, SaveSage, PointsFly, CardOptimizer, CardSaathi and others). PointProof focuses on three things:

- **Verifiable answers.** Each figure shows the clause, source link and date it came from. The LLM extracts; code calculates.
- **Devaluation radar.** Watches public bank terms, detects changes, explains them, and shows each user the rupee impact on their own spending.
- **Privacy first.** No SMS or inbox reading, no card numbers. Statements are uploaded by choice, personal data is masked, and users can delete everything.

## User journeys

1. **Set up a wallet.** Pick the cards you hold from a list.
2. **Ask before you pay.** "₹40,000 on Amazon in the sale, which card?" Get the best card, the reward in rupees, caps that apply, the runner-up, and the clauses behind it.
3. **Check past spending.** Upload a statement PDF; see what you earned, what the best card would have earned, and the gap.
4. **Get warned about changes.** When a bank changes a card's terms, get an alert with what changed and what it costs you per year.
5. **Compare a new card.** "Is card X worth it for me?" Answered from your actual spending, fees and fee waivers.
6. **Decide before the renewal fee.** Before a card's anniversary, see whether to keep, downgrade or cancel it, priced from your own spending.
7. **Chase only the milestones that pay.** See how close you are to each milestone and fee waiver, and whether the remaining spend is worth it.

## Launch scope

Everything below ships in the first public launch. Later releases come from user feedback.

| Area | Feature |
| --- | --- |
| Card data | Knowledge pipeline: fetch public T&Cs, extract reward rules into a typed schema, human review queue, versioned rules store |
| Card data | Rewards engine: base rate, category and merchant accelerators, caps, exclusions (fuel, rent, wallet loads), milestones |
| Assistant | Chat assistant with tools (my cards, calculate reward, search terms) and cited answers |
| Assistant | New card advisor using the user's own spending |
| Assistant | Keep, downgrade or cancel verdict before each renewal fee |
| Statements | Statement upload: PDF parsing, personal data masking, merchant categorisation, missed-rewards report |
| Alerts | Devaluation radar: scheduled re-fetch, document diff, change summary, per-user rupee impact, in-app notification |
| Alerts | Public card change history: a dated log of each card's term changes |
| Alerts | Points expiry reminders; milestone and fee waiver tracker |
| Alerts | Notifications tab in the web app (the only alert channel at launch) |
| Product | Mobile-first web app: sign-in, wallet, chat, card pages showing each rule and its source |
| Platform | Eval suite and tracing of every LLM call; prompt caching, merchant category cache, cheaper model for simple steps |

**After launch, guided by feedback:** Hindi answers, email alerts, reward check (credited points against expected), iOS and Android apps.

**Out of scope:** storing card numbers, reading SMS or email, linking bank accounts, applying for cards, affiliate links.

## Launch cards

30 cards from 9 issuers at public launch; the first 15 for the private beta. Each card is checked on the bank's site before extraction, and any card no longer issued is swapped out.

| Card | Issuer | Type | Ready by |
| --- | --- | --- | --- |
| Platinum Reserve | American Express | Premium points | Beta |
| Sapphiro | ICICI Bank | Premium lifestyle | Beta |
| Live+ | HSBC | Cashback | Beta |
| TravelOne | HSBC | Travel points | Beta |
| Regalia Gold | HDFC Bank | Premium points | Beta |
| Swiggy | HDFC Bank | Co-brand cashback | Beta |
| Infinia | HDFC Bank | Super-premium points | Beta |
| Diners Club Black Metal | HDFC Bank | Premium points | Beta |
| Millennia | HDFC Bank | Cashback | Beta |
| Tata Neu Infinity | HDFC Bank | Co-brand | Beta |
| Cashback | SBI Card | Cashback | Beta |
| Amazon Pay | ICICI Bank | Co-brand cashback | Beta |
| Flipkart | Axis Bank | Co-brand cashback | Beta |
| Atlas | Axis Bank | Travel miles | Beta |
| Airtel | Axis Bank | Co-brand cashback | Beta |
| Magnus | Axis Bank | Super-premium points | Launch |
| Horizon | Axis Bank | Travel miles | Launch |
| Marriott Bonvoy | HDFC Bank | Hotel co-brand | Launch |
| Emeralde Private Metal | ICICI Bank | Super-premium | Launch |
| Coral | ICICI Bank | Entry rewards | Launch |
| SimplyCLICK | SBI Card | Online rewards | Launch |
| Elite | SBI Card | Premium points | Launch |
| PRIME | SBI Card | Premium points | Launch |
| Membership Rewards | American Express | Points | Launch |
| Platinum Charge | American Express | Super-premium charge | Launch |
| Gold Charge | American Express | Points charge | Launch |
| Wealth | IDFC FIRST Bank | Premium points | Launch |
| Select | IDFC FIRST Bank | Rewards | Launch |
| Zenith+ | AU Small Finance Bank | Premium points | Launch |
| Marquee | Yes Bank | Premium points | Launch |

## Architecture

```
 Web app (Next.js) --HTTPS--> Core API (Java, Spring Boot) ------> Postgres + pgvector
                                |  auth, wallet, card pages          Redis (job queue, cache)
                                |  rewards engine (pure code)        Object storage (raw docs,
                                |  rule review queue                   statements, auto-deleted)
                                |  radar scheduler (ShedLock)
                     jobs, chat |  ^ reward calls
                                v  |
                         AI service (Python, FastAPI) --> Claude API
                           chat agent with tools        --> bank websites (public terms)
                           terms extraction
                           statement parsing
                           change summaries
```

Only the AI service calls the LLM. When the chat agent needs a reward figure, it calls the core API's rewards engine, so numbers never come from the model.

- **Core API:** Java 21, Spring Boot, JPA, Flyway migrations, scheduled jobs with ShedLock, OpenAPI contract shared with the AI service.
- **AI service:** Python, FastAPI, Claude API with structured outputs and tool use, pgvector search over terms text, tracing of every LLM call with cost and latency.
- **Between services:** Redis job queue with retries and idempotent jobs for slow work; HTTP for chat and reward calls.
- **Frontend:** Next.js with TypeScript.
- **Ops:** Docker Compose locally, GitHub Actions CI running tests and evals, a low-cost cloud host with managed Postgres.

## AI components and evals

| AI job | How it works | How it is measured |
| --- | --- | --- |
| Reward rule extraction | Terms text in, typed rule set out, with the exact source sentence for each rule. Schema checks reject bad output; low confidence goes to a review queue | Field-level accuracy against hand-checked rules |
| Chat assistant | Agent calls tools for the user's cards, the rewards engine and terms search, then answers with citations. It cannot state a number the engine did not return | Test questions with known answers: correct card, correct rupee figure, citation present |
| Transaction categorisation | Merchant names mapped to reward categories by a cheap model, cached per merchant | Accuracy on a labelled set of merchant strings |
| Change detection | New terms diffed against the stored version; the LLM summarises only the changes; the engine re-runs each user's spending | Recall on past real devaluations replayed from saved document versions |

**Guardrails:** text in bank documents is treated as data, never instructions (prompt-injection defence); personal data is masked before any statement text reaches the LLM; answers state the source date and decline out-of-scope questions; evals run in CI on every prompt or model change and block merges below the agreed score.

## Data, privacy and legal limits

- **Card terms:** public product pages, MITC documents and reward T&C PDFs from bank websites. Each rule keeps its source URL, fetch date and document version. Public pages only, fetched slowly, following each site's robots rules.
- **Statements:** uploaded PDFs only. Raw files are deleted after parsing; only masked transactions are kept. One-click account and data deletion.
- **Privacy law:** designed around India's Digital Personal Data Protection Act: consent, purpose limitation, deletion on request. Current rules to be checked before public launch.
- **Not linked:** no bank logins, no account aggregator, no SMS or email access.
- **Disclaimer:** an information tool, not financial advice.

## Budget

A hard cap of about $10 a month for LLM usage and hosting: the cheapest capable model for chat and categorisation, a stronger model only for one-off rule extraction, caching, per-user daily limits, and a spend guard that disables AI features before the cap is reached.

## Timeline

Built feature by feature, end to end; everything ships together at the public launch. Full plan with stories and acceptance criteria: [`docs/plan/roadmap.md`](docs/plan/roadmap.md).

| Week | Done when |
| --- | --- |
| 1 to 2 | Foundations; rewards engine proven by tests |
| 3 to 5 | Knowledge pipeline with review (5 cards by week 3); sign-in and wallet; cited card pages; best card for a purchase |
| 6 | Private beta with 15 cards; 10 to 20 invited testers |
| 7 to 9 | Chat assistant; statement upload and missed rewards; notifications tab |
| 10 to 12 | Devaluation radar and change history (25 cards); expiry reminders; milestone tracker; new card advisor and renewal verdict (30 cards) |
| 13 | Beta fixes, privacy review, public launch (mid-March 2027) |

## Local verification without paid models

Run `./scripts/check-local.sh fast` for the engine, AI and web checks. Run `./scripts/check-local.sh full` with Docker running to include backend integration tests. Both use mock inference and override provider credentials for the check process only. Prepare Java 21, Node, npm and uv first. Install web dependencies with `npm ci` in web, run `uv sync --locked` in ai-service and populate the Gradle cache before running offline checks. Docker may download missing test images.
Keep `ALLOW_PAID_MODELS=false`. Use `LLM_MODE=mock` for fixtures or `LLM_MODE=local` for local Ollama.
