# F4 Card pages with citations: challenges

### C1. An unknown card returned status 200, not 404

- **Task:** F4 web pages, 2026-12-17
- **Problem:** the Playwright test `an unknown card is a 404` failed: `Expected: 404, Received: 200`, although the page showed "This page could not be found."
- **Why it was hard:** with `cacheComponents: true`, Next.js sends the prerendered static shell (header, frame) first and streams the card part after it. By the time the card lookup calls `notFound()`, the status line is already on the wire.
- **What we tried:** (1) calling `notFound()` in `generateMetadata`, expecting crawlers to get blocking metadata and a real 404; a request with a Googlebot user agent still got 200, because the shell is static. (2) Considered a lookup in `proxy.ts`, rejected as one extra API call per page view.
- **Resolution:** accept the soft 404 and rely on the `noindex` robots tag Next.js adds to not-found output; the test now checks the heading and the tag. See F4 D10.
- **Lesson:** streaming trades away the HTTP status: once the first byte is sent, errors can only be expressed in the body, so decide early which routes must answer with a true status.

### C2. The test helper's golden examples failed against the fixture rule set

- **Task:** F4 backend tests, 2026-12-17
- **Problem:** the first run of the new integration tests failed at publish with 422 "golden examples failed": dining ₹1,500 expected 200, engine gave 400.
- **Why it was hard:** the helper was written from memory of the F2 mock (which uses a 5x example), but the core-api fixture `extraction-gold.json` is 10x on dining.
- **What we tried:** read the engine's explanation in the 422 body, then the fixture: 4 points per ₹150 × 10 on ₹1,500 is 400.
- **Resolution:** the helper's expected value is 400 and the tests use rule key `dining-10x`. The engine was right; the test data was wrong.
- **Lesson:** the golden-example gate caught a wrong expectation in our own test code, which is exactly its job for real cards.

### C3. A leftover Next.js server broke the screenshot run

- **Task:** F4 review-gate screenshots, 2026-12-17
- **Problem:** the screenshot script timed out waiting for "Report a problem"; the browser console showed 500s for the page's JavaScript.
- **Why it was hard:** the new server failed to start (`EADDRINUSE` on 3100) and the old one, from before the rebuild, kept serving HTML that pointed to chunks the new build had replaced, so nothing hydrated.
- **What we tried:** stopping by command line did not match (the process names itself `next-server`); listed processes, stopped the ones this session started by PID, restarted both servers.
- **Resolution:** screenshots retaken from a clean start. No code change.
- **Lesson:** when a page renders but nothing is clickable, check hydration errors before debugging the component.
