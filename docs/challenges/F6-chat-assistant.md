# F6 Chat assistant: challenges

## C1. Dates and ids let made-up small numbers through the grounding check

- **Problem:** the first version allowed any number found anywhere in a tool result's text. The grounding eval case
  "Gold gives 1% back here, rank 2 overall" passed, though no tool said 1% (13 of 14 bad replies caught). The "01" of
  `"fetched_at": "2026-12-01T10:00:00Z"` and the `rank` field supplied the 1 and the 2.
- **Why it was hard:** tool results are mostly metadata by volume; a plain regex over JSON cannot tell a figure from a
  date or an id, and small numbers (1, 2, 5) are exactly the ones a model invents as percentages.
- **What was tried:** the regex over the raw text (failed the case above).
- **Resolution:** `claimable()` in `app/chat/grounding.py` walks the parsed JSON, takes numeric values and numbers
  written inside text values (bank quotes, explanation steps), and skips metadata keys (`id`, `*_id`, `*_at`, `rank`,
  `version`, `position`, `url`). Now 14 of 14 bad replies are caught with no false alarm. See D6, D9.
- **Lesson:** a safety check needs adversarial cases written before it is trusted; the eval found what the unit tests
  did not.

## C2. The LLM mock could not play a tool loop

- **Problem:** the F2 mock picks a recording by the last user message. In a tool loop the last user message is a
  `tool_result` with no text, so the second call matched nothing (or the default) and the turn failed. After that, a
  test of the history failed because the mock kept the request by reference and the agent kept appending to the same
  list: the "first call" showed five messages.
- **Why it was hard:** the mock had to stay compatible with the extraction, statement and change recordings.
- **What was tried:** matching on any user text in the request (would also match questions from earlier turns).
- **Resolution:** a recording may have `steps`; the question is the last user message that has text, and the step is
  the number of assistant messages after it. The mock deep-copies each request. Older recordings work unchanged
  (`app/llm/mock.py`, tests in `tests/test_chat.py`).
- **Lesson:** a fake that stores arguments by reference can make a correct program look wrong; copy at the boundary.
