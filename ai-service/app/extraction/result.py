"""What one extraction returns (F2 D2).

The rule schema has no quote field, so quotes travel beside it.
"""

from pydantic import BaseModel, ConfigDict, Field

from app.extraction.rule_set_model import RuleSet


class Citation(BaseModel):
    model_config = ConfigDict(extra="forbid")
    rule_key: str = Field(
        description="Key of the rule this sentence supports, e.g. base or dining-5x."
    )
    quote: str = Field(
        description="The supporting sentence, copied word for word from the document."
    )


class NotStated(BaseModel):
    model_config = ConfigDict(extra="forbid")
    topic: str = Field(description="What is missing, e.g. points expiry.")
    note: str = Field(description="What the document leaves out or leaves unclear.")


class ExtractionResult(BaseModel):
    model_config = ConfigDict(extra="forbid")
    rule_set: RuleSet
    citations: list[Citation]
    not_stated: list[NotStated]

    def rule_keys(self) -> list[str]:
        """Every rule key in the rule set, in document order."""
        rs = self.rule_set
        keys = [rs.earn.key.root]
        for group in (rs.accelerators, rs.caps, rs.exclusions, rs.milestones, rs.redemption):
            keys += [item.key.root for item in group or []]
        if rs.fees:
            keys.append(rs.fees.key.root)
        keys += [item.key.root for item in rs.not_modelled or []]
        return keys
