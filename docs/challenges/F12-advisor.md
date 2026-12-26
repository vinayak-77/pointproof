# F12 New card advisor and keep, downgrade or cancel verdict: challenges

### C1. The hero figure came out at body size

- **Task:** F12 screenshots, 2026-12-20
- **Problem:** on the first screenshots the advisor and verdict hero figures (₹2,400.00, ₹14,400.00) were the same size as body text, failing the review gate's "largest element" check.
- **Why it was hard:** the classes `text-4xl` and `sm:text-5xl` raised no error. The theme replaces Tailwind's font sizes with the seven Ledger sizes (`text-2xl` = 40px, `text-3xl` = 56px), so unknown sizes simply produce no CSS; lint, typecheck and the browser tests all passed.
- **What we tried:** compared with the wallet page's hero classes and `globals.css`.
- **Resolution:** both heroes use `text-2xl sm:text-3xl` (40px on phones, 56px on wide screens).
- **Lesson:** in this theme a missing size or colour class fails silently; the screenshots are the test.

### C2. Ledger rows ran off the screen at 360px

- **Task:** F12 screenshots, 2026-12-20
- **Problem:** at 360px the ranked cards squeezed the card name into one word a line ("Demo / Bank / Gold") while the right-hand column (net, fee line, gain line) did not wrap and ran past the screen edge.
- **Why it was hard:** the F11 layout (name left, figure block right with `shrink-0`) works for short figures; F12's explanatory lines are long sentences.
- **What we tried:** a narrower right column still overflowed with "₹2,400.00 rewards, ₹999.00 fee waived".
- **Resolution:** each row's first line holds only the name and the proofed net; the explanation lines sit below across the full width (right-aligned from `sm`). The same layout is used on the verdict page.
- **Lesson:** keep only the figure on the line it shares with a name; let sentences have their own line.
