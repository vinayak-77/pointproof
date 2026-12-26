# ai-service for the app on localhost: the API, the worker and the setup share this image.
# Build context: the repository root.
FROM python:3.12-slim
RUN pip install --no-cache-dir uv
WORKDIR /srv
COPY ai-service/pyproject.toml ai-service/uv.lock ./
RUN uv sync --frozen --no-dev --no-cache
COPY ai-service/app app
COPY ai-service/prompts prompts
COPY ai-service/prepared prepared
COPY ai-service/models.yaml ./
ENV PATH=/srv/.venv/bin:$PATH PYTHONUNBUFFERED=1
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000"]
