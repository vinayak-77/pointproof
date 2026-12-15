"""Reads models.yaml: which model each task uses and what every model costs."""

from dataclasses import dataclass
from decimal import Decimal
from functools import lru_cache
from pathlib import Path

import yaml

MODELS_FILE = Path(__file__).resolve().parents[2] / "models.yaml"


@dataclass(frozen=True)
class Price:
    input: Decimal
    output: Decimal
    cache_read: Decimal


@dataclass(frozen=True)
class TaskModel:
    model: str
    effort: str
    max_tokens: int


@dataclass(frozen=True)
class ModelsConfig:
    extract: TaskModel
    prices: dict[str, Price]


def load_models(path: Path = MODELS_FILE) -> ModelsConfig:
    raw = yaml.safe_load(path.read_text())
    prices = {
        name: Price(
            input=Decimal(str(p["input"])),
            output=Decimal(str(p["output"])),
            # A model without a cache price is charged its input price, never less.
            cache_read=Decimal(str(p.get("cache_read", p["input"]))),
        )
        for name, p in raw["prices_usd_per_million"].items()
    }
    extract = TaskModel(**raw["extract"])
    if extract.model not in prices:
        raise ValueError(f"no price for {extract.model} in {path.name}")
    return ModelsConfig(extract=extract, prices=prices)


@lru_cache
def get_models() -> ModelsConfig:
    return load_models()
