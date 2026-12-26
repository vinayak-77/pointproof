# Chat evals (F6-S5)

Two sets, both about the one rule that matters most: the assistant never states a figure the rewards engine did not
give.

## grounding.jsonl (free, runs in CI)

25 hand-labelled replies, each with the tool result it was written from and the question. 11 should pass (figures
copied from the tool result, from the question, or quoted from a bank sentence the tool returned). 14 should fail:
wrong figures, a difference or percentage the model worked out, a yearly projection, tax added, "3 lakh" in place of
the written figure, citation keys the tools never returned, and small numbers that only appear in a date or an id.

```
cd ai-service && uv run python -m app.evals.run_chat     # writes results/latest.json
```

Gate (tests/test_chat_eval.py): every bad reply caught, no false alarm.

## questions.jsonl (needs a running stack)

12 questions about the fictional Demo Bank cards, each with the card, figure and citation a right answer must have.
The runner asks the agent through a running core-api as one local user who holds Demo Bank Gold and Demo Cashback,
and scores correct card, figure present, citation present and grounded outcome.

```
cd ai-service && uv run python -m app.evals.run_chat --questions --user-id <id>           # LLM_MODE=mock: $0
cd ai-service && LLM_MODE=live uv run python -m app.evals.run_chat --questions --user-id <id> --spend
```

In mock mode only the recorded turns in `ai-service/fixtures/llm/chat/` answer, so this checks the plumbing, not the
model. The roadmap asks for 100 questions with expected card, figure and citation; that needs real published cards
(open assumption in docs/decisions/F6-chat-assistant.md). A live run of 12 questions on Claude Haiku 5.5 costs about
one cent.
