"""POST /agent/turn (F6): core-api sends one checked, stored question; the answer streams back as
Server-Sent Events. Only core-api may call it (the shared service token)."""

import hmac
from collections.abc import AsyncIterator
from typing import Annotated, Any

from fastapi import APIRouter, Depends, Header, HTTPException
from fastapi.responses import StreamingResponse
from pydantic import BaseModel, Field

from app.chat.agent import PURPOSE, ChatAgent
from app.core_client import CoreClient
from app.extraction.config import get_models
from app.llm.cap import MonthlyCap
from app.llm.mock import MockAnthropic, client_for
from app.settings import Settings, get_settings

router = APIRouter()


class Turn(BaseModel):
    role: str
    text: str


class TurnRequest(BaseModel):
    conversation_id: int
    user_id: int
    message: str = Field(min_length=1, max_length=1000)
    history: list[Turn] = []
    summary: str | None = None


SettingsDep = Annotated[Settings, Depends(get_settings)]


def authorised(settings: SettingsDep, authorization: Annotated[str, Header()] = "") -> None:
    token = settings.service_token
    if not token or not hmac.compare_digest(authorization, f"Bearer {token}"):
        raise HTTPException(status_code=401, detail="service token required")


def agent_factory(settings: SettingsDep) -> ChatAgent:
    """A ChatAgent with its own core client; the stream closes the client when it ends."""
    core = CoreClient(settings.core_api_url, settings.service_token, timeout=20.0)
    models = get_models()
    client: Any = None
    if settings.llm_mode != "live" or settings.anthropic_api_key:
        cap = MonthlyCap(core, models, settings.llm_monthly_cap_usd)
        client = client_for(settings, PURPOSE, cap)
    local = settings.local_llm_model if settings.llm_mode == "local" else None
    return ChatAgent(
        client, core, models, mocked=isinstance(client, MockAnthropic), local_model=local
    )


@router.post("/agent/turn", dependencies=[Depends(authorised)])
async def turn(
    request: TurnRequest, agent: Annotated[ChatAgent, Depends(agent_factory)]
) -> StreamingResponse:
    body = request.model_dump()

    async def events() -> AsyncIterator[str]:
        try:
            async for event in agent.turn(body):
                yield event.sse()
        finally:
            await agent.aclose()

    return StreamingResponse(
        events(),
        media_type="text/event-stream",
        headers={"Cache-Control": "no-store", "X-Accel-Buffering": "no"},
    )
