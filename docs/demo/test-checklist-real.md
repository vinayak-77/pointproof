# Testing PointProof, end to end

Everything here is real: the banks' own terms, a free AI model on your computer, your sign-in. It costs nothing. Every
result below was seen on the running app on 26 December 2026. If a bank changes its terms, the figures can change too.

Do the steps in order the first time, because later ones use what earlier ones saved. About 45 minutes, of which reading
the bank rules is the longest part.

## 1. Before you start

1. Open Docker Desktop and Ollama.
2. On a 16 GB Mac, stop other heavy apps. The AI model alone uses about 7.4 GB.
3. In the project folder run `./pointproof.sh start`. It prints the address and the admin password.

Not set up yet? See [run-it.md](../run-it.md).

## 2. Approve the bank rules (once)

Until you do this, no card can be added to a wallet.

| Try | Expect |
| --- | --- |
| Open http://localhost:3000/admin, user `admin`, the printed password | "Rules waiting for a person" and two drafts: Regalia Gold and Live+. |
| Open a draft and click a rule | The bank's sentence is marked in its document on the right. |
| Read and approve each rule | The number of open rules goes down. Publish stays off while any is open. |
| Regalia Gold, **Base earn** | Decide this one with care. The web page says both "5 Reward Points" and "4RPs" per ₹200. The rule uses 5, as the terms PDF does. |
| **Publish** each card | Purchases worked out by hand run through the engine first. A wrong result blocks publishing. |
| `/cards` | "2 cards have verified rules, out of 2 listed." |
| `/cards/hsbc-live-plus`, **show the bank's wording** on any rule | The exact sentence, the bank's site and the date it was read. |

## 3. Sign in and add your cards

| Try | Expect |
| --- | --- |
| `/signin`, your email, **Get a code**, then type 000000 | "That code is not right (4 attempts left)." |
| `./pointproof.sh code` in the terminal, type that code | You are signed in. With Gmail set up, the code comes by email instead. |
| **Add a card**, both cards | The wallet shows 2, each with its milestones and fee waiver. |
| **Edit details** on Live+, card anniversary Jan 2026, **Save** | The fee waiver row starts counting: ₹0 of ₹2,00,000, until 31 Dec 2026. If today is already in 2027, use Jan 2027. |
| **Edit details**, a 16-digit number as the nickname, **Save** | Refused. PointProof never needs a card number. |
| **Add points** on Regalia Gold: 12,000 and a date within 60 days | "12,000 pts" with the days left, worth ₹7,800.00 as vouchers. Live+ has no such button, because it earns cashback. |

## 4. Which card should I use? (`/ask`)

Choose **Paid how** as shown and leave the category alone. The caps in these results count from zero, so do this before
recording other spends this month.

| Shop and amount | Paid how | Best card | The other card | Why |
| --- | --- | --- | --- | --- |
| Starbucks, 1,500 | In a shop | Live+ ₹150.00 | Regalia Gold ₹5.25 | 10% on dining. 7 steps of ₹200 at 5 points, ₹0.15 each. |
| Swiggy, 2,000 | Online | Live+ ₹200.00 | Regalia Gold ₹7.50 | 10% on food delivery. |
| Amazon, 5,000 | Online | Live+ ₹75.00 | Regalia Gold ₹18.75 | HSBC leaves Amazon out of the 10%, so 1.5%. |
| Myntra, 4,000 | Online | Regalia Gold ₹75.00 | Live+ ₹60.00 | 5X points at Myntra, and Live+ gives only 1.5% there. |
| Indian Oil, 2,000 | In a shop | both ₹0.00 | | Neither card rewards fuel. |
| Swiggy, 20,000 | Online | Live+ ₹1,200.00 | Regalia Gold ₹75.00 | 10% would be ₹2,000. The monthly cap stops it at ₹1,200. |
| Raju Kirana Corner, 800 | In a shop | "PointProof does not know this shop yet" | | Pick Groceries: Live+ ₹80.00, Regalia Gold ₹3.00. |

| Then | Expect |
| --- | --- |
| Select the dotted ₹150.00 on Starbucks | The working: ₹22.50 at 1.5%, plus ₹127.50 to reach 10%, and the bank's sentences. |
| **I paid with Live+** on Starbucks, 1,500 | "Recorded. It now counts towards Live+'s limits." |
| Swiggy, 20,000 again | ₹1,050.00, not ₹1,200.00. The ₹150 you just earned used part of the cap. |

## 5. Ask in your own words (`/ask/chat`)

The first answer after a start is slow, because the model has to load. The rest depends on your Mac.

| Ask | Expect |
| --- | --- |
| Which card for dinner at Starbucks, ₹1,500? | Live+, with ₹150.00. |
| What annual fees do my cards charge? | ₹999 for Live+ and ₹2,500 for Regalia Gold, with small source numbers. |
| Do my cards give airport lounge access? | Regalia Gold: 3 visits in India a quarter after spending ₹60,000 in the quarter before. |
| Select a small number in the answer | The bank's sentence, and where it came from. |
| Should I invest in shares? | "I can only help with credit card rewards, fees and terms." |
| **New chat** | An empty chat. The old one is listed under Earlier chats. |

Wording changes from one run to the next. The figures must not. If the model's answer fails the check twice, you get a plain
standard reply instead. That is the safety net working, not a crash.

## 6. Statements (`/statements`)

| Try | Expect |
| --- | --- |
| Upload any file that is not a PDF | "This is not a PDF". |
| Upload [sample-statement.pdf](sample-statement.pdf) for Regalia Gold | "Reading the statement". The page updates by itself. It took about 5 minutes on a server without a graphics chip. |
| When it is ready | **₹1,042.35 more with the best card for each purchase.** Earned ₹327.75, best possible ₹1,370.10, spent ₹24,530.50. |
| The list of transactions | 9 rows. The ₹35.40 markup fee is left out, because a bank charge is not a purchase. |
| The UPI row | "UPI-[NAME] [UPI]": the name and UPI id were hidden before the AI read it. |
| "Not sorted" rows, choose a category | The totals are worked out again. |
| Groceries, BigBasket ₹2,310.50 | Live+ gives nothing: its ₹1,200 for October is used up. HSBC's own example says so. |
| Your own statement | The same report for your spending. Compare the rows with the PDF, because the model can miss one. |

The sample is made up, so you can show it on a shared screen. Use your own statement for a real test.

## 7. A year of spending

| Try | Expect |
| --- | --- |
| `/advisor`, **Fill in the questionnaire**: Dining 8,000, Groceries 12,000, Online shopping 10,000, Other 15,000 | Live+ ₹17,100.00 a year after fees, Regalia Gold ₹7,025.00. By hand: ₹1,200 × 12, plus 1.5% of ₹1,80,000. |
| Wallet, **Keep, downgrade or cancel this card?** on Regalia Gold | The three choices with a yearly figure each, and the bank's fee sentence. |

## 8. Alerts, reports and your account

| Try | Expect |
| --- | --- |
| `/notifications` | "Regalia Gold statement is ready". Points and milestone reminders come from daily jobs. |
| A card page, **show the bank's wording** on a rule, **Report a problem** | "Thanks. A person will check this rule against the bank's document." It appears at `/admin/reports`. The rule does not change by itself. |
| **Send feedback** at the bottom of a page | It appears at `/admin/feedback`. |
| `/admin`, a card at the bottom, **Read the terms again** | About ten seconds later the list says "unchanged", unless the bank changed its text. |
| `/account`, **Delete my account**. Use a second email, never your main one | You are signed out: "Your account is deleted." That email cannot sign up again until everything is removed, about 7 days later. |

## 9. The automated tests

```bash
cd core-api && ./gradlew test                      # Java, needs Docker
cd ai-service && uv run pytest                     # Python
cd web && npm test && npm run build && npm run e2e # web and browser
```

They use made-up data and no AI model, so they take minutes and cost nothing. GitHub runs them on every change.

## Not included

- **More cards.** Only HDFC Regalia Gold and HSBC Live+ are set up. More need their pages added at `/admin/cards/new`.
- **A change in a bank's terms on demand.** The app checks once a day while it runs, and shows one when a bank makes one.
- **Google sign-in:** built, off until you create a free client id.
- **Hosting:** localhost only, as you chose.
