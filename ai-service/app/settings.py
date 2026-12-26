"""Settings for the AI service, read from the environment or the repo's .env file."""

from decimal import Decimal
from functools import lru_cache
from typing import Literal

from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=("../.env", ".env"), extra="ignore")

    core_api_url: str = "http://localhost:8080"
    service_token: str = ""
    redis_url: str = "redis://localhost:6379"
    object_store_url: str = "http://localhost:9000"
    rustfs_access_key: str = ""
    rustfs_secret_key: str = ""
    bucket: str = "pointproof"
    # Hard stop for extraction spend, all time (F2 D11).
    # Prepaid credit with auto-reload off is the second stop.
    llm_extract_budget_usd: Decimal = Decimal("5")
    # F7: all-time cap for reading statements of unknown layouts with the model (live mode only).
    llm_statement_budget_usd: Decimal = Decimal("1")
    # F9: all-time cap for labelling changed passages of card terms (LLM_MODE=live only).
    llm_change_budget_usd: Decimal = Decimal("1")
    # R1: stop for ALL model calls in a UTC month (live mode only), on top of the caps above.
    llm_monthly_cap_usd: Decimal = Decimal("10")
    anthropic_api_key: str = ""
    # "mock" (default) answers every model call from recorded files and costs nothing;
    # "live" calls the Claude API and needs ANTHROPIC_API_KEY.
    # Switching to live is a spending decision.
    # "local" sends chat to a free model on this machine (Ollama) and keeps recordings for every
    # other purpose. It costs nothing and no question leaves the machine.
    llm_mode: Literal["mock", "live", "local"] = "mock"
    local_llm_url: str = "http://localhost:11434"
    local_llm_model: str = "qwen3:8b"
    # The interview demo only: the fictional Demo Bank's pages come from app/demo/bank, not the web.
    demo_bank: bool = False
    worker_name: str = "worker-1"


@lru_cache
def get_settings() -> Settings:
    return Settings()
