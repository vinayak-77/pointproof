import json
from pathlib import Path

import jsonschema
import pytest

from app.extraction.llm import output_schema
from app.extraction.result import ExtractionResult
from app.extraction.rule_set_model import RuleSet

ROOT = Path(__file__).resolve().parents[2]
SCHEMA = json.loads((ROOT / "schema" / "reward-rules.schema.json").read_text())
EXAMPLES = sorted((ROOT / "schema" / "examples").glob("*.json"))


@pytest.mark.parametrize("path", EXAMPLES, ids=lambda p: p.stem)
def test_every_schema_example_round_trips_through_the_model(path: Path) -> None:
    original = json.loads(path.read_text())
    dumped = RuleSet.model_validate(original).model_dump(
        mode="json", by_alias=True, exclude_none=True
    )
    jsonschema.Draft202012Validator(SCHEMA).validate(dumped)
    assert dumped == original


def _walk(node, seen_refs: list[str]) -> bool:
    if isinstance(node, dict):
        if "oneOf" in node:
            return True
        if "$ref" in node:
            seen_refs.append(node["$ref"])
        return any(_walk(v, seen_refs) for v in node.values())
    if isinstance(node, list):
        return any(_walk(v, seen_refs) for v in node)
    return False


def _self_referencing(schema: dict) -> list[str]:
    """Definitions whose body (directly) refers to themselves."""
    out = []
    for name, body in schema.get("$defs", {}).items():
        refs: list[str] = []
        _walk(body, refs)
        if f"#/$defs/{name}" in refs:
            out.append(name)
    return out


@pytest.mark.parametrize(
    "schema", [ExtractionResult.model_json_schema(), output_schema()], ids=["model", "sent"]
)
def test_structured_output_schema_has_no_oneof_and_no_recursion(schema: dict) -> None:
    refs: list[str] = []
    assert not _walk(schema, refs)
    assert _self_referencing(schema) == []
