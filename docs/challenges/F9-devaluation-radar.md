# F9 Devaluation radar: challenges

### C1. The nightly run test found nothing to refresh

- **Problem:** `RadarIT.theNightlyRunIsClaimedOncePerDate` expected one refresh after publishing a card and got 0. The
  log said `radar: card 1 skipped: refresh 1 is still fetching`.
- **Why it was hard:** the card was published, active and had a source, so the query looked right.
- **What was tried:** checking the card and source filters first (fine), then reading the log line.
- **Resolution:** adding a card through `/admin/cards` starts its first refresh, and `RefreshService` refuses a second
  one while it runs. That is the right behaviour, so the test now checks the skip (0 started) and then marks the
  refresh done before expecting 1. See D4.
- **Lesson:** a scheduled job meets whatever state the day left behind; test the "already busy" case on purpose.

### C2. A case-only change produced no passage at all

- **Problem:** the first eval run caught 14 of 15 changes; the miss was a pair where only letter case changed.
- **Why it was hard:** the case was written expecting a passage labelled cosmetic, but the diff compares blocks
  case-folded, so no passage exists.
- **What was tried:** comparing case-sensitively, which turned every heading-case tweak on a bank page into a passage.
- **Resolution:** kept case-folded comparison (D2) and corrected the eval case to expect no passage; the reason is
  written in the case's note.
- **Lesson:** decide what "no change" means before writing the eval, or the eval tests a different design.

### C3. The 360px admin bar wrapped "Failed jobs" onto two lines

- **Problem:** adding a fifth admin link ("Changes") made the 360px screenshot show "Failed / jobs" and "Add a / card"
  split across lines.
- **Resolution:** nav links no longer wrap inside a label and the bar wraps whole links instead (`whitespace-nowrap`,
  `flex-wrap`).
- **Lesson:** every new nav item needs the narrowest screenshot, not just the page it links to.
