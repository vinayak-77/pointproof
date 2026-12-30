---
name: pointproof-ui
description: Use when building or changing anything a PointProof user sees - pages, components, layouts, colours, fonts, copy, empty or loading states, charts - in web/ (Next.js, Tailwind), or when a screen looks generic, template-like or "AI generated".
---

# PointProof UI

## Overview

PointProof is a finance instrument. It should feel like a precise, calm tool that a careful person trusts with money: a well-set financial newspaper crossed with a trading terminal. **Numbers are the heroes; proof is one tap away; everything else gets out of the way.**

The default Tailwind look (slate and emerald, rounded-2xl cards, pill badges, gradients, uppercase eyebrows over every section) is what makes an app look AI generated. Every visual value comes from the tokens below, never from Tailwind's default palette.

## Design language: "Ledger"

| Principle | What it means on screen |
| --- | --- |
| Numbers first | Each screen has one hero figure (usually rupees), set largest on the screen. Everything else supports it. |
| Rules, not boxes | Separate content with 1px hairline rules and whitespace. Panels only where content is a distinct object (a card, a sheet). |
| Proof on demand | Every engine figure carries a proof mark; tapping it opens the clause, source and date. |
| Quiet colour | Ink on paper. One brand accent. Colour carries meaning (gain, loss, caution), never decoration. |
| Editorial type | Serif for display headings and quoted bank clauses; sans for UI and figures. |

## Tokens (source of truth: `web/src/styles/tokens.css`)

Use only these, through Tailwind theme names (`bg-paper`, `text-ink-2`, `border-rule`, `text-loss`). The Tailwind theme **replaces** the default colours, radii, shadows and font sizes rather than extending them (`@theme` in Tailwind v4, `theme` in `tailwind.config.ts` in v3), so classes like `slate-500` or `rounded-2xl` do not compile. No arbitrary hex values in components.

| Token | Light | Dark | Use |
| --- | --- | --- | --- |
| `paper` | `#F7F5F0` | `#0F1113` | page background |
| `surface` | `#FFFFFF` | `#16191C` | sheets, inputs, card objects |
| `ink` | `#14171A` | `#ECE8E0` | primary text, hero figures |
| `ink-2` | `#4A5058` | `#B4B0A8` | secondary text |
| `ink-3` | `#636970` | `#94989E` | labels, metadata, proof underline |
| `rule` | `#E3DFD6` | `#2A2E33` | hairlines, input borders |
| `accent` | `#0E5E4A` | `#5FB89A` | brand, primary action, gain |
| `accent-soft` | `#E4EFEA` | `#173129` | selected row, winner background |
| `loss` | `#B4361F` | `#EA8570` | devaluation, money lost |
| `caution` | `#935808` | `#D9A441` | caps near limit, unverified |
| `on-accent` | `#FFFFFF` | `#0F1113` | text on `accent` (primary buttons) |
| `scrim` | `rgb(20 23 26 / 0.4)` | `rgb(0 0 0 / 0.6)` | backdrop behind sheets |

Every text colour above passes WCAG AA (4.5:1 or better) on `paper`, `surface` and `accent-soft`, in both themes (checked 2026-12-11). `on-accent` on `accent` is 7.7:1 (light) and 7.9:1 (dark). Check any new pair with a contrast tool and note the ratio in the decision log.

- **Type:** IBM Plex Sans (UI, all figures, `font-feature-settings: "tnum"`), IBM Plex Serif (display headings, quoted clauses in italic), via `next/font`. Scale: 12, 14, 16, 20, 28, 40, 56 px. Hero figure 40 (mobile) / 56 (desktop), weight 500, tight tracking (-0.02em).
- **Space:** 4px base: 4, 8, 12, 16, 24, 32, 48, 64.
- **Shape:** radius 6px on controls, 10px on sheets and card objects, nothing larger. No shadows except one for floating sheets and popovers (`0 8px 24px rgb(0 0 0 / 0.12)`).
- **Motion:** 150 to 200ms ease-out for sheets and state changes. Figures never count up or animate. Respect `prefers-reduced-motion`.

## Signature elements

1. **Proof mark.** Every figure from the engine has a 1px dotted underline in `ink-3`. Tapping it opens the **proof sheet**: the bank's clause in Plex Serif italic, the document name, "as read on 30 Nov 2026", the rule version, and "Report a problem". The proof sheet is how PointProof is recognised. Use it everywhere a figure appears.
2. **Ledger rows.** Comparisons (cards for a purchase, missed rewards by category, renewal options) are rows divided by hairlines: name left, figure right-aligned in tabular numerals, the difference in `ink-3` below. Not a grid of cards.
3. **Card objects.** A wallet card is drawn as a card-ratio rectangle (85.6:54) on `surface`, with a hairline border, the issuer in letter-spaced small caps and the card name in Plex Sans. No bank logos, no gradients, no fake chips or numbers.

## Numbers and money

- Format with `Intl.NumberFormat('en-IN')` for Indian grouping (₹1,50,000). Use one shared `formatRupees(paise)` and `formatPoints(n)` helper; never format inline.
- Show paise only when non-zero or when two figures are compared side by side.
- A loss is shown with a minus sign, the word ("costs you") and `loss` colour; never colour alone.
- Points are labelled "pts" in `ink-3` after the figure. The rupee value is always the hero; points are secondary.
- The UI never does reward arithmetic, not even a subtraction. A difference such as "₹25.00 less" comes from the API. It is shown as plain `ink-3` text next to the two proofed figures it derives from, without its own proof mark.

## Copy

Plain, specific, number-first. "HDFC Regalia Gold earns ₹40 here, ₹25 more than your Live+." Sentence case everywhere. No exclamation marks, emoji, or words like unlock, supercharge, seamless, magic, smart, effortless.

## Building a screen

1. **Brief, in the PR or chat, before code:** the user's job on this screen, the hero figure, three levels of hierarchy, and the states: loading, empty, error, stale terms (rule older than 30 days), no wallet cards. Put components behind a state prop (`loading | error | ready`) so every state can be rendered for screenshots.
2. **Build with tokens and the shared components** (`ProofFigure`, `ProofSheet`, `LedgerRow`, `CardObject`, `Money`). Add to them rather than styling one-offs.
3. **Look at it.** Screenshot with Playwright at 360×800 and 1280×800, light and dark, and read the screenshots yourself.
4. **Run the review gate below** on the screenshots and code. Fix every failure, then screenshot again.
5. **Log decisions** with the `decision-log` skill, and attach the screenshots to the PR.

## Review gate (every item must be true)

- [ ] The hero figure is the largest element and is readable at arm's length on 360px.
- [ ] Every engine figure is a `ProofFigure` that opens a proof sheet.
- [ ] Only theme tokens appear in class names: grep the diff for `slate-|gray-|zinc-|emerald-|sky-|indigo-|violet-|purple-|#[0-9a-fA-F]{3,6}` and get nothing outside `tokens.css`.
- [ ] No gradients, `backdrop-blur`, `rounded-2xl` or larger, `shadow-lg` on in-page content, pill badges used as decoration, emoji, sparkle or robot icons, or icons in coloured circles.
- [ ] Sections are separated by rules and space; at most one uppercase label per screen.
- [ ] Comparisons use ledger rows, right-aligned tabular figures.
- [ ] Every state from the brief is built and screenshotted.
- [ ] Contrast AA, visible focus rings, tap targets at least 44px, works with keyboard only.
- [ ] Copy follows the rules above; no placeholder or lorem text ships.
- [ ] Side by side with Stripe's dashboard, Mercury or Zerodha Kite, it would not look out of place. If it looks like a template, it fails.

## Common mistakes

| Mistake | Fix |
| --- | --- |
| Wrapping every block in a bordered rounded card | Use rules and whitespace; reserve panels for objects |
| Accent colour on badges, icons and headings | Accent only for the primary action and gain |
| Points as the big number | Rupees are the hero; points sit beside in `ink-3` |
| Citation hidden in a generic "Sources" accordion | Proof mark on the figure itself |
| Info boxes with ⓘ for every note | A single line in `ink-2` under the figure it explains |
