# Running PointProof on your computer

Everything is real and costs ₹0: the banks' own terms, a free AI model on your computer, your sign-in and your
statements. Nothing you upload leaves the computer. It needs a Mac with 16 GB of memory and about 15 GB of free disk.

## First time

1. Install [Docker Desktop](https://www.docker.com/products/docker-desktop/) and open it. In Settings, Resources, give it 5 GB of
   memory and leave the rest for the AI model.
2. Install [Ollama](https://ollama.com/download) and open it.
3. In the project folder: `git pull`, then `./pointproof.sh start`. The first run downloads about 5 GB for the model and
   builds the app, so use good Wi-Fi. It ends by printing the addresses and the admin password.
4. Open `/admin` (user `admin`). HDFC Regalia Gold and HSBC Live+ wait for your review. Open each one, click a rule, read
   the bank's sentence marked on the right, and approve or reject it. Then press Publish. Until you do, no card can be
   added to a wallet.
5. Sign in at `/signin` with your own email. `./pointproof.sh code` prints the code.

**Check one line with care:** HDFC's web page says both "5 Reward Points" and "4RPs" per ₹200. The rules use 5, as the
terms PDF does.

### Sign-in codes by email (optional)

In `infra/local/.env`, fill in `SMTP_HOST=smtp.gmail.com`, `SMTP_USER` with your address and `SMTP_PASSWORD` with an app
password (Google Account, Security, App passwords; it needs 2-step verification). Run `./pointproof.sh start` again. Git
ignores this file.

## A walk for an interview

| Step | Open | Show | Say |
| --- | --- | --- | --- |
| 1 | `/admin`, a published card | A rule beside the bank's sentence | The AI reads, code checks the quote, a person approves. |
| 2 | `/wallet` | Milestones and the fee waiver | Every rupee comes from a plain Java rules engine. |
| 3 | `/ask` | Starbucks, ₹1,500, dining | Live+ earns ₹150, Regalia Gold ₹5.25. |
| 4 | `/ask/chat` | "Which card for dinner at Starbucks, ₹1,500?" | The model picks tools and words. A check blocks any number the engine did not give. |
| 5 | `/statements` | A statement read earlier | Names, card digits and UPI ids are masked before the model sees the text. |
| 6 | `/advisor` | Which card suits a year of spending | The same engine over twelve months. |

Ask one chat question a few minutes before, so the model is loaded. Upload the statement beforehand, because reading one
takes minutes. A real change in a bank's terms cannot be shown on demand: the radar checks once a day while
the app is running, and shows one when a bank makes one.

## Be plain about these

- Two cards are in. More need their pages registered at `/admin/cards/new`, and a review.
- The two cards' terms were read once by a stronger model, and that reading is used only while the bank's text stays word
  for word the same. The draft shows who read it. New wording is read by the local model, which makes more mistakes.
- A small local model is slower and less exact than a paid one. Figures are still safe, because it never supplies them.
- The automated tests use a fictional Demo Bank and recorded answers, as tests should.

## If something goes wrong

| What you see | Do |
| --- | --- |
| "Docker is not running" or "Ollama is not running" | Open that app, wait a little, run the command again |
| Port 3000 is in use | `WEB_PORT=3001 ./pointproof.sh start` |
| The first card list is empty | Look at `/admin/jobs`; the bank's site may have refused or timed out. Retry there |
| Chat or statements are slow | `POINTPROOF_MODEL=qwen3:4b ./pointproof.sh start` (faster, less exact) |
| You pulled new code | `./pointproof.sh build`, then `./pointproof.sh start` |
| Start again from nothing | `./pointproof.sh reset` (deletes your account, statements and reviews here) |
| Anything else | `./pointproof.sh logs core-api` (or `web`, `ai-service`, `worker`) |
