# Showing PointProof in an interview

Everything runs on your Mac and costs ₹0. The cards, bank and spending are fictional.

## Once, the day before

1. Install and open Docker Desktop. Give it at least 6 GB of memory (Settings, Resources).
2. For real chat answers, install [Ollama](https://ollama.com), open it, and run `ollama pull qwen3:8b` (about 5 GB).
   Without it, chat gives recorded answers to the questions listed below.
3. In the project folder run `./demo.sh start`. The first build downloads a lot, so do it on good Wi-Fi.
4. Ask chat one question, so the model is loaded and you know its speed.

## On the day

`./demo.sh reset` gives a clean start and prints the addresses, the sign-in code and the admin password. It takes well
under a minute once built. After that no internet is needed.

## A 7-minute walk

| Step | Open | Show | Say |
| --- | --- | --- | --- |
| 1 | `/signin` | Sign in with the code on the page | Sign-in codes are stored hashed and work once. |
| 2 | `/wallet` | Points about to expire, the fee waiver, "Keep, downgrade or cancel" | Every rupee comes from a plain Java rules engine. |
| 3 | `/ask/chat` | "Which card for dinner at Starbucks, ₹1,500?", then tap the small 1 | The model picks tools and words. A check blocks any number the engine did not give. |
| 4 | `/statements` | Upload `infra/demo/out/demo-statement.pdf` | Name, phone and UPI id are masked before anything else reads them. |
| 5 | `/advisor` | The card you do not hold wins | Same engine, a year of your spending. |
| 6 | Terminal | `./demo.sh change-terms` | The bank has just made the Gold card worse. |
| 7 | `/admin`, Demo Bank Gold | "Read the terms again", then Changes, then the draft: approve six rules, publish | Nothing reaches users until a person checks each rule against the bank's sentence. |
| 8 | `/notifications` | "About ₹2,880 a year less" | The change priced on this user's own spending. |

Step 7 is the best part. Practise it once; `./demo.sh reset` puts everything back.

## Be plain about these

- Demo Bank is fictional. No real card is published yet.
- The "AI" that reads the bank page and labels changes gives recorded answers here. The draft page says "read by mock".
  The code for the real model is there and tested, but it has not been run for money.
- Chat is a real model only when `demo.sh` prints "real answers from qwen3:8b".

## Chat questions with recorded answers

"Which card for dinner at Starbucks, ₹1,500?", "What is the annual fee on Demo Bank Gold?", "Do my cards have lounge
access?" and "Should I invest in shares?" (declined). Anything else gets a general reply.

After step 7 two recordings are out of date, and the check notices. Starbucks then shows the engine's new figures (₹40.00
against ₹15.00), which is worth showing. The annual fee question says it cannot answer with checked figures, so ask that
one before step 6.

## If something goes wrong

| What you see | Do |
| --- | --- |
| "Docker is not running" | Open Docker Desktop, wait for it, run the command again |
| Port 3000 is in use | `WEB_PORT=3001 ./demo.sh start` |
| A page looks wrong or data is odd | `./demo.sh reset` |
| Chat is slow | `ollama pull qwen3:4b`, then `LOCAL_LLM_MODEL=qwen3:4b ./demo.sh start` |
| You changed code | `./demo.sh build`, then `./demo.sh start` |
| Anything else | `./demo.sh logs core-api` (or `web`, `ai-service`, `worker`) |
