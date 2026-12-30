# F3 Local quality improvements

### D1. Retire previous sign-in codes

- **Area:** Java and PostgreSQL
- **Decided by:** Codex (for review)
- **Decision:** Lock the email within the transaction and index email_code uniquely by email where used_at is null. Retire ambiguous rows on upgrade.
- **Why:** The first request has no row to lock. Each accepted replacement must make all earlier codes unusable.
- **Alternatives considered:**
  1. Ordering unused rows by time lets an older one resurface after verification.
  2. An in-memory lock cannot coordinate multiple application instances.
- **Trade-off accepted:** A user with tied legacy requests may need a fresh code.
- **Revisit if:** the code delivery model changes.
- **Assumptions to confirm:** none.

### D2. Keep the code as text

- **Area:** Web
- **Decided by:** Codex (for review)
- **Decision:** Preserve leading zeroes and normalize whitespace and hyphens on paste. Block edits while pending and clear the old code when returning to email.
- **Why:** A six-digit code is an identifier. The destination must also stay inside the app.
- **Alternatives considered:**
  1. A number input loses leading zeroes.
  2. Native maxlength can silently accept the first six digits of a longer paste.
- **Trade-off accepted:** Other pasted formats require correction.
- **Revisit if:** the issuer changes its code format.
- **Assumptions to confirm:** none.

### D3. Mask before inference

- **Area:** Python
- **Decided by:** Codex (for review)
- **Decision:** Match grouped phone digits and address lines regardless of address case.
- **Why:** Formatting differences and overlapping names can leak fragments into a prompt.
- **Alternatives considered:**
  1. Exact string replacement misses case changes.
  2. Asking the model to redact sends the original data to it first.
- **Trade-off accepted:** Pattern matching may over-mask and cannot guarantee anonymity.
- **Revisit if:** new fixture evaluations expose a missed format.
- **Assumptions to confirm:** none.

### D4. Reject malformed local model replies

- **Area:** Python
- **Decided by:** Codex (for review)
- **Decision:** Check the response envelope and usage counts and keep malformed or incomplete results out of the normal success path.
- **Why:** Unexpected model data must take the existing failure path without a server traceback.
- **Alternatives considered:**
  1. Coercing invalid counts hides bad usage data.
  2. Replaying the response body in user errors can disclose document text.
- **Trade-off accepted:** A damaged response may require retry or manual entry.
- **Revisit if:** the local inference contract changes.
- **Assumptions to confirm:** none.

### D5. Verify without hosted inference

- **Area:** Workflow
- **Decided by:** Codex (for review)
- **Decision:** Use a fast or full local check with explicit mock settings, empty provider keys and offline build-tool dependency resolution.
- **Why:** A developer can run the same checks without accidentally enabling hosted inference from .env.
- **Alternatives considered:**
  1. A cloud-only workflow depends on runner availability.
  2. Always running integration tests would require Docker even for engine work.
- **Trade-off accepted:** Gradle and uv need populated caches. Full runs need Docker.
- **Revisit if:** the toolchain or CI checks change.
- **Assumptions to confirm:** none.

### D6. Batch the published rules

- **Area:** Java and PostgreSQL
- **Decided by:** Codex (for review)
- **Decision:** Load published rows once by distinct wallet card IDs. Replay purchases separately per wallet entry.
- **Why:** Rule versions belong to a card product while history belongs to an individual entry.
- **Alternatives considered:**
  1. One rule query per entry duplicates round trips.
  2. Sharing replay state would mix two cards’ balances.
- **Trade-off accepted:** The request holds a small map of rule rows.
- **Revisit if:** the wallet size limit changes.
- **Assumptions to confirm:** none.

### D7. Require a separate spending opt-in

- **Area:** AI
- **Decided by:** Codex (for review)
- **Decision:** Block hosted clients and extraction spending unless ALLOW_PAID_MODELS is explicitly enabled. Keep it false for this setup.
- **Why:** A saved key is insufficient evidence of a current spending decision.
- **Alternatives considered:**
  1. Budget caps still allow nonzero spend.
  2. Deleting live adapters would remove existing integration coverage.
- **Trade-off accepted:** Legacy live configurations fail closed.
- **Revisit if:** hosted adapters are retired.
- **Assumptions to confirm:** none.

### D8. Make comparison the primary action

- **Area:** Web
- **Decided by:** Codex (for review)
- **Decision:** Use an example-free landing explanation, a persistent desktop sidebar, labelled phone navigation and a purchase workspace with evidence next to results.
- **Why:** A person should find the comparison quickly and understand the basis for the recommendation.
- **Alternatives considered:**
  1. A sample reward invented in the page would bypass the engine.
  2. A single wide navigation row crowds phone controls.
- **Trade-off accepted:** The comparison stacks on narrow screens.
- **Revisit if:** mobile navigation grows beyond five links.
- **Assumptions to confirm:** none.
