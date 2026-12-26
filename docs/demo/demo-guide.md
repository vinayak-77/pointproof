# Interview demo: how to run it and what to say

Everything runs on your Mac for ₹0. To set it up, see [run-it.md](../run-it.md). To test it first, use the
[test checklist](test-checklist-real.md).

## The day before

1. Run `./pointproof.sh start`, and check that both cards are published at `/admin`.
2. Sign in and add both cards.
3. Upload [sample-statement.pdf](sample-statement.pdf) for Regalia Gold and wait until it is read. It is made up, so nothing
   of yours is on the shared screen. Never read a statement live: it takes minutes.
4. Fill in the questionnaire at `/advisor`.
5. Walk through the table below once, and time it.

## 15 minutes before

1. Close heavy apps. The AI model needs about 7.4 GB of a 16 GB Mac. If Grievly is running, stop it unless you will show it.
2. Open Docker Desktop and Ollama, then run `./pointproof.sh start`.
3. Ask one chat question, so the model is loaded.
4. Open the tabs you need, set the zoom to 125%, and turn on Do Not Disturb.
5. Keep the admin password out of sight. It is printed by `start`.

## The five-minute walkthrough

| Step | Do | Say |
| --- | --- | --- |
| 1 | `/ask`: Starbucks, 1,500, In a shop | "Two real cards. Live+ gives ₹150, Regalia Gold ₹5.25. Most people never work this out." |
| 2 | Select the dotted ₹150 | "This is the idea of the product: every figure opens its proof. The steps, the bank's exact sentence, and the date it was read." |
| 3 | `/ask`: Myntra, 4,000, Online | "Now the other card wins. HSBC leaves Myntra out of its 10%, in a footnote." |
| 4 | `/ask/chat`: "Do my cards give airport lounge access?" | "The model chooses what to look up and writes the words. It cannot add a number: code checks every figure and source against what the tools returned." |
| 5 | While it thinks, talk about the design | "Java does the money, Python does the language, and they never swap jobs." |
| 6 | `/statements`, the sample report | "It read a layout it had never seen. Names and card digits were hidden before the model saw it. This card earned ₹327, and the best choice each time would have earned ₹1,370." |
| 7 | `/admin`, a published card, one rule | "The AI proposes a rule, code checks the quote is really in the document, and a person approves it. Then examples worked out by hand must pass." |

If a question needs more depth: the caps (Swiggy, 20,000 gives ₹1,200, not ₹2,000), `/advisor` for a year of spending, or
the engine's tests in `core-api/engine`.

## Say these before you are asked

- **"The model is a small free one on my laptop."** It is slower and less exact than a paid one. It cannot make a figure
  wrong, because it never supplies one. One setting switches to a paid model.
- **"A stronger model read these two cards' terms once."** The free model read a base rate of 10% where the bank says 1.5%.
  The stored reading is used only while the bank's text is unchanged, and I approved every rule. Say the last part only once
  you have done it.
- **"The statement on screen is made up."** The app reads real ones the same way.
- **"Two cards, one computer, no users yet."**

## What changes at full launch

| Part | Now | At launch | Cost |
| --- | --- | --- | --- |
| Where it runs | Your Mac, localhost | One small server with a domain and HTTPS | A monthly fee, not chosen yet |
| AI for chat and statements | Free model on the Mac | A paid model, by setting `LLM_MODE=live` and a key | Capped in code at $10 a month |
| Reading a new card's terms | Two stored readings | A paid model reads them, a person still approves | Capped in code at $5 in all |
| Sign-in email | Shown by `./pointproof.sh code`, or your Gmail | An email service | Depends on the service |
| Who can join | Only you | Invited people first (`INVITE_ONLY=true`) | None |

The engine, the review, the checks on quotes and figures, and the pages stay the same.

## Video script (about two and a half minutes)

Record at 1280 px wide, light mode, with QuickTime. Have the chat answer and the statement ready in tabs, and cut the waiting.

| Time | On screen | Voice |
| --- | --- | --- |
| 0:00 | Wallet with both cards | "Every credit card in India has its own rules: rates, caps, and shops that do not count. PointProof reads them and tells you which card to use." |
| 0:15 | `/ask`, Starbucks, ₹1,500 | "Dinner for ₹1,500. One card gives ₹150 back. The other gives ₹5.25." |
| 0:30 | The proof panel | "Select the figure and you see why: each step, and the bank's own sentence." |
| 0:50 | `/ask`, Swiggy, ₹20,000 | "Ten percent would be ₹2,000. The bank caps it at ₹1,200, and the engine knows." |
| 1:05 | Chat, the lounge answer | "You can ask in your own words. The AI looks things up and writes the sentence. Code rejects any number that did not come from the bank or the engine." |
| 1:30 | The statement report | "Give it a statement and it shows what you missed: ₹1,042 in one month on this sample." |
| 1:50 | `/admin`, a rule beside its sentence | "Nothing reaches a user until its quote is found in the bank's document and a person approves it." |
| 2:10 | The flow diagram in `docs/explainers/REAL-local.md` | "A Java engine does the money, a Python service does the language, and it all runs on my laptop for free." |

## If something goes wrong

| You see | Do |
| --- | --- |
| Chat is slow | Show `/ask` instead. It uses no AI and answers at once. |
| Chat says it could not answer | Say it: "The check refused an answer it could not prove." Then ask again. |
| The Mac is slow | Close apps, or stop Grievly with `infra/local.sh stop` (or `infra/demo.sh stop`) in its folder. |
| "Docker is not running" or "Ollama is not running" | Open that app, wait a little, run `start` again. |
| Anything else | The table at the end of [run-it.md](../run-it.md). |
