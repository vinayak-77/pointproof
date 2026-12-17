# F3 Accounts, web app and wallet: challenges

### C1. Page prefetches raced to refresh the same token and signed the user out

- **Task:** F3 web session, 2026-12-17
- **Problem:** the browser test "the proxy refreshes an access token about to expire" failed: after sign-in the account page showed the sign-in form. With a 30-second access token, the wallet page and Next.js prefetches of `/ask`, `/statements`, `/notifications` and `/account` all reached the proxy at once with the same refresh cookie. The first rotated it; the rest presented a used token, got 401, and their responses deleted the cookies.
- **Why it was hard:** strict reuse detection is the point of rotation (a reused token means theft), but a browser legitimately sends parallel requests the server cannot coordinate.
- **What we tried:** considered serialising refreshes in the browser (prefetches are outside our code) and dropping reuse detection (loses theft detection).
- **Resolution:** a 30-second grace: a token used less than 30 seconds ago answers 409 and revokes nothing; the proxy passes such a request through without touching cookies, and the winning response carries the new ones. After 30 seconds reuse still revokes the family. See F3 D3 and D7; covered by `AuthIT.refreshRotatesAndAReusedTokenEndsTheWholeSignIn` and the e2e test.
- **Lesson:** security rules written for one request at a time meet browsers that make many at once; design token rotation for concurrency from the start.

### C2. Rejected refreshes came back as 500

- **Task:** F3 core tests, 2026-12-17
- **Problem:** three integration tests expected 401 or 409 from `/auth/refresh` and `/auth/logout` flows and got 500.
- **Why it was hard:** the 401 was thrown on purpose, inside `RefreshTokens.rotate` (`@Transactional`), called from `AccountService.refresh` (`@Transactional(noRollbackFor = ApiException.class)`). The inner method marked the shared transaction rollback-only; the outer one then tried to commit and Spring threw `UnexpectedRollbackException`.
- **What we tried:** read the server log for the 500's cause, then the propagation of both annotations.
- **Resolution:** `rotate` also declares `noRollbackFor = ApiException.class`, which is also what we want: revoking a family on reuse must be committed even though the request fails.
- **Lesson:** "throw to reject" and "commit what we did before rejecting" pull in opposite directions in Spring transactions; say which exceptions keep the work, on every layer.
