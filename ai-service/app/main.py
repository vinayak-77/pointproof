from fastapi import FastAPI

from app.chat.api import router as chat_router
from app.settings import get_settings

app = FastAPI(title="PointProof AI service")
app.include_router(chat_router)


@app.get("/health")
def health() -> dict[str, str]:
    # llm_mode says whether model calls are recorded answers ("mock", $0) or the real API ("live").
    return {"status": "ok", "llm_mode": get_settings().llm_mode}
