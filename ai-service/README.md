# ai-service

PointProof AI service (FastAPI, Python 3.12, uv). See the repo root `CLAUDE.md` and `docs/design/solution-design.md`.

```
uv sync                                   # install dependencies
uv run uvicorn app.main:app --reload      # run on http://localhost:8000 (GET /health)
uv run pytest -q                          # tests
uv run ruff check . && uv run ruff format --check .
```
