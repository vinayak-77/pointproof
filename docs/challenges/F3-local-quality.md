# F3 Local quality challenges

### C1. Establishing a working baseline

- **Task:** F3 local review, 2026-12-30
- **Problem:** The first Gradle run could not complete. Docker was unavailable and some dependencies were uncached.
- **Why it was hard:** A missing integration dependency can look like an application failure.
- **What we tried:** Ran the engine separately, populated dependency caches and started Docker Desktop.
- **Resolution:** Ran both layers with the full local check. See [D5](../decisions/F3-local-quality.md).
- **Lesson:** Verify prerequisites before diagnosing failing assertions.

### C2. Browser verification

- **Task:** F3 local review, 2026-12-30
- **Problem:** The bundled browser was absent and a temporary test copy could not find the core fixtures.
- **Why it was hard:** Browser installation and fixture paths are independent of the web build.
- **What we tried:** Checked the installed Chrome channel and the repository fixture location.
- **Resolution:** Used installed Chrome and the original mock fixture paths. See [D8](../decisions/F3-local-quality.md).
- **Lesson:** Keep browser overrides separate from product code.

### C3. Focus moved before the comparison was visible

- **Task:** F5 comparison review, 2026-12-30
- **Problem:** With a delayed response, Chrome could attempt focus before the loading state cleared.
- **Why it was hard:** The answer and the end of a React transition can arrive on different renders.
- **What we tried:** Checked the region position and keyboard focus at phone width and repeated the check with reduced motion.
- **Resolution:** Wait for the pending flag to clear and focus on the next frame. The Ask browser test checks both focus and visible area. See [D8](../decisions/F3-local-quality.md).
- **Lesson:** A successful response still needs a visible, reachable result.
