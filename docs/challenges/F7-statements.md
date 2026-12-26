# F7 Statements and missed rewards: challenges

### C1. The upload answered 500 the first time

- **Task:** F7 core-api upload, 2026-12-20
- **Problem:** `StatementsIT` failed: the upload returned 500 after the PDF was stored.
- **Why it was hard:** the log showed a constraint violation on `job`, not anything in the statement code.
- **What we tried:** read the job table's migrations; `job_type_check` only allowed `terms.fetch` and `terms.extract`.
- **Resolution:** V8 drops and re-creates the check with `statement.parse` (D1).
- **Lesson:** every new job type needs the database check updated in the same migration.

### C2. Worker errors would have reached users

- **Task:** F7 failure path, 2026-12-20
- **Problem:** the first design copied the job's error text into the statement for the page to show, which would have shown things like "core-api 400 on /internal/..." to users.
- **Why it was hard:** the user does need some failures explained (a wrong password), so hiding all of them was not right either.
- **What we tried:** traced where the statement's `error` column was filled; it was the job's raw failure text.
- **Resolution:** the worker sends a written message to `/failed` only for problems the user can fix; core-api shows a generic message otherwise (D9).
- **Lesson:** decide which side writes the user's words before wiring the error path.

### C3. The roadmap's "password only in the job payload" would have stored it

- **Task:** F7 upload, 2026-12-20
- **Problem:** the roadmap said to pass the PDF password only in the job payload, but job payloads are rows in Postgres and appear on the admin jobs page.
- **Why it was hard:** following the plan literally would break its own rule that the password is never stored.
- **What we tried:** considered encrypting the payload field; the ciphertext would still outlive the job.
- **Resolution:** Redis key with a one-hour TTL, deleted when the job ends; a test checks no text column holds it (D2).
- **Lesson:** check where a "temporary" value actually lives before trusting the word.

### C4. A failed-statement screenshot caught the loading state

- **Task:** F7 screenshots, 2026-12-20
- **Problem:** `failed-1280-light.png` showed only "Loading the statement..." though the test for the same page passed.
- **Why it was hard:** waiting for network idle is not enough with streamed Suspense content.
- **What we tried:** looked at the screenshot set rather than trusting the script's success.
- **Resolution:** the script waits for the failure message before the shot; also hid the report notes on a failed statement, which only made sense with figures.
- **Lesson:** wait for content, not for the network.
