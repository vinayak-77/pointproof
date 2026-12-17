# F8 Notifications tab: challenges

### C1. The first page with a dynamic segment broke the production build

- **Task:** F8 notification detail page, 2026-12-17
- **Problem:** `npm run build` failed with "Route /notifications/[id]: Next.js encountered URL data `usePathname()` in a Client Component outside of `<Suspense>`", pointing at `AppShell`.
- **Why it was hard:** `AppShell` had used `usePathname()` since F3 without trouble. With `cacheComponents` on, Next.js prerenders a shell for each route; every earlier signed-in route was static, so the path was known at build time. `/notifications/[id]` is the first signed-in route whose path is only known per request.
- **What we tried:** the two fixes the error offers: `export const instant = false` (makes the whole route block on the request) or a Suspense boundary.
- **Resolution:** the navigation links that read the path now render inside `<Suspense>`, with the same links unmarked as the fallback; the current-page marks stream in. The rest of the shell is prerendered as before. See D4.
- **Lesson:** under prerendering, any hook that reads the URL is request data; keep it in the smallest component and give it a Suspense boundary from the start.

### C2. The unread count's accessible name had a stray space

- **Task:** F8 browser tests, 2026-12-17
- **Problem:** the test looked for a link named "Notifications, 3 unread" and found none; the page snapshot showed "Notifications , 3 unread".
- **Why it was hard:** the count is a separate element (visible "3" hidden from screen readers, plus a screen-reader-only ", 3 unread"); browsers join inline elements in an accessible name with a space.
- **What we tried:** read the accessibility tree in the failed test's snapshot.
- **Resolution:** the tests match `/^Notifications ?, 3 unread$/`. Screen readers read both forms the same way, so the markup stays.
- **Lesson:** assert accessible names from the snapshot, not from the source text.
