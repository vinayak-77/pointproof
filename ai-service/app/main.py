from fastapi import FastAPI

app = FastAPI(title="PointProof AI service")


@app.get("/health")
def health() -> dict[str, str]:
    return {"status": "ok"}
