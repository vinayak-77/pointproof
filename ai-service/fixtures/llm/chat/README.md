# Recorded chat turns (LLM_MODE=mock)

Each file plays one whole turn: `steps[0]` answers the first model call after the user's question,
`steps[1]` the call after the first tool results, and so on. They were written by hand for the
fictional Demo Bank cards; every figure in a final answer is one that core-api's tools return for
Demo Bank Gold and Demo Cashback (see core-api's RecommendIT), so the grounding check passes.

| File | Matches a question containing | Tools |
| --- | --- | --- |
| starbucks.json | Starbucks | recommend_card |
| annual-fee.json | annual fee | get_card_rules |
| lounge.json | lounge | search_terms |
| invest.json | invest | none (out of scope, declined) |
| default.json | anything else | none |
