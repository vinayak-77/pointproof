# Generated from schema/reward-rules.schema.json by scripts/generate_rule_model.sh. Do not edit.

from __future__ import annotations

from enum import Enum
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field, RootModel


class RewardUnit(Enum):
    points = "points"
    cashback = "cashback"


class Key(RootModel[str]):
    root: str = Field(
        ...,
        description="Stable identifier of a rule, card or merchant: lower-case letters, digits and hyphens.",
        pattern="^[a-z0-9][a-z0-9-]*$",
    )


class Rounding(Enum):
    floor_per_txn = "floor_per_txn"
    floor_on_cycle_total = "floor_on_cycle_total"


class ResetPeriod(Enum):
    statement_cycle = "statement_cycle"
    calendar_month = "calendar_month"
    calendar_quarter = "calendar_quarter"
    card_year = "card_year"


class Category(Enum):
    dining = "dining"
    food_delivery = "food_delivery"
    groceries = "groceries"
    online_shopping = "online_shopping"
    shopping = "shopping"
    travel = "travel"
    flights = "flights"
    hotels = "hotels"
    fuel = "fuel"
    rent = "rent"
    property_management = "property_management"
    wallet_load = "wallet_load"
    money_transfer = "money_transfer"
    utilities = "utilities"
    government = "government"
    tolls = "tolls"
    insurance = "insurance"
    education = "education"
    healthcare = "healthcare"
    charity = "charity"
    jewellery = "jewellery"
    gambling = "gambling"
    business_services = "business_services"
    emi = "emi"
    entertainment = "entertainment"
    other = "other"


class ConditionCategories(RootModel[list[Category]]):
    root: list[Category] = Field(
        ..., description="Matches when the purchase category is one of these.", min_length=1
    )


class ConditionMerchants(RootModel[list[Key]]):
    root: list[Key] = Field(
        ...,
        description="Matches when the normalised merchant key (from the merchant catalogue) is one of these, compared exactly.",
        min_length=1,
    )


class ConditionChannel(Enum):
    online = "online"
    offline = "offline"
    upi = "upi"


class ConditionChannels(RootModel[list[ConditionChannel]]):
    root: list[ConditionChannel] = Field(
        ..., description="Matches when the purchase channel is one of these.", min_length=1
    )


class ConditionInternational(RootModel[bool]):
    root: bool = Field(
        ...,
        description="true matches international purchases only; false matches domestic purchases only.",
    )


class ConditionMinAmount(RootModel[float]):
    root: float = Field(
        ..., description="Matches when the purchase amount in rupees is at least this.", gt=0.0
    )


class ConditionLeaf(BaseModel):
    model_config = ConfigDict(
        extra="forbid",
    )
    categories: ConditionCategories | None = None
    merchants: ConditionMerchants | None = None
    channels: ConditionChannels | None = None
    international: ConditionInternational | None = None
    min_amount: ConditionMinAmount | None = None


class Condition(BaseModel):
    model_config = ConfigDict(
        extra="forbid",
    )
    categories: ConditionCategories | None = None
    merchants: ConditionMerchants | None = None
    channels: ConditionChannels | None = None
    international: ConditionInternational | None = None
    min_amount: ConditionMinAmount | None = None
    any: list[ConditionLeaf] | None = Field(None, min_length=1)
    not_: ConditionLeaf | None = Field(None, alias="not")


class MinTxnAmount(RootModel[float]):
    root: float = Field(
        ...,
        description="Purchases below this amount in rupees earn nothing (base, accelerators and caps) but still count towards milestones.",
        gt=0.0,
    )


class EarnPointsPerAmount(BaseModel):
    model_config = ConfigDict(
        extra="forbid",
    )
    key: Key
    type: Literal["points_per_amount"]
    points: int = Field(..., ge=1)
    per_amount: float = Field(..., gt=0.0)
    rounding: Rounding
    min_txn_amount: MinTxnAmount | None = None


class EarnPercent(BaseModel):
    model_config = ConfigDict(
        extra="forbid",
    )
    key: Key
    type: Literal["percent"]
    percent: float = Field(..., gt=0.0, le=100.0)
    rounding: Rounding
    min_txn_amount: MinTxnAmount | None = None


class Earn(BaseModel):
    model_config = ConfigDict(
        extra="forbid",
    )
    type: Literal["multiplier"]
    factor: float = Field(..., gt=0.0)


class Earn1(BaseModel):
    model_config = ConfigDict(
        extra="forbid",
    )
    type: Literal["percent"]
    percent: float = Field(..., gt=0.0, le=100.0)


class Accelerator(BaseModel):
    model_config = ConfigDict(
        extra="forbid",
    )
    key: Key
    when: Condition
    earn: Earn | Earn1
    cap: Key | None = Field(
        None, description="Key of the cap linked to this accelerator; see caps for the scope rule."
    )


class AppliesTo(Enum):
    bonus_only = "bonus_only"
    total = "total"


class Cap(BaseModel):
    model_config = ConfigDict(
        extra="forbid",
    )
    key: Key
    limit: float = Field(
        ..., description="In the card's reward unit: points, or rupees of cashback.", gt=0.0
    )
    period: ResetPeriod
    applies_to: AppliesTo = Field(
        ...,
        description="bonus_only: only the part above the base rate is capped, so the base rate continues after the cap is full. total: everything the purchase earns is capped.",
    )
    when: Condition | None = None


class ExcludesFromEnum(Enum):
    earn = "earn"
    milestones = "milestones"


class Exclusion(BaseModel):
    model_config = ConfigDict(
        extra="forbid",
    )
    key: Key
    when: Condition
    excludes_from: list[ExcludesFromEnum] | None = Field(
        None,
        description="What matching purchases are removed from. Absent means both earn and milestones.",
        min_length=1,
    )


class Reward1(BaseModel):
    model_config = ConfigDict(
        extra="forbid",
    )
    type: Literal["bonus"]
    amount: float = Field(..., gt=0.0)


class Reward2(BaseModel):
    model_config = ConfigDict(
        extra="forbid",
    )
    type: Literal["voucher"]
    value: float = Field(..., gt=0.0)
    description: str = Field(..., min_length=1)


class Reward3(BaseModel):
    model_config = ConfigDict(
        extra="forbid",
    )
    type: Literal["benefit"]
    description: str = Field(..., min_length=1)


class Reward(RootModel[Reward1 | Reward2 | Reward3]):
    root: Reward1 | Reward2 | Reward3


class Type(Enum):
    statement_credit = "statement_credit"
    partner_portal = "partner_portal"
    air_miles = "air_miles"
    vouchers = "vouchers"
    cashback = "cashback"


class RedemptionOption(BaseModel):
    model_config = ConfigDict(
        extra="forbid",
    )
    key: Key
    type: Type
    value_per_point: float = Field(
        ..., description="Rupee value of one point through this option.", gt=0.0
    )
    max_points_per_month: int | None = Field(None, ge=1)
    max_share_of_booking: float | None = Field(
        None,
        description="Largest share of a booking that points may pay, from 0 (exclusive) to 1.",
        gt=0.0,
        le=1.0,
    )


class Fees(BaseModel):
    model_config = ConfigDict(
        extra="forbid",
    )
    key: Key
    annual_fee: float = Field(..., description="Annual fee in rupees, before tax.", ge=0.0)
    waiver_spend: float | None = Field(
        ...,
        description="Spend in a card year, in rupees, that waives the next annual fee; null when there is no waiver.",
        gt=0.0,
    )


class NotModelledItem(BaseModel):
    model_config = ConfigDict(
        extra="forbid",
    )
    key: Key
    quote: str = Field(..., min_length=1)
    reason: str = Field(..., min_length=1)


class Milestone(BaseModel):
    model_config = ConfigDict(
        extra="forbid",
    )
    key: Key
    spend_threshold: float = Field(
        ..., description="Spend in rupees within the period that reaches the milestone.", gt=0.0
    )
    period: ResetPeriod | Literal["card_setup_window"] = Field(
        ...,
        description="A reset period, or card_setup_window: the first window_days days from the card open date, end exclusive.",
    )
    window_days: int | None = Field(
        None,
        description="Length of the card setup window. Required when period is card_setup_window, and allowed only then.",
        ge=1,
    )
    reward: Reward


class RuleSet(BaseModel):
    model_config = ConfigDict(
        extra="forbid",
    )
    schema_version: Literal[2] = Field(
        ...,
        description="Version of this schema. Bumped only when a new kind of building block is added.",
    )
    card: Key = Field(
        ..., description="Catalogue key of the card product, for example demo-bank-gold."
    )
    version: int = Field(
        ...,
        description="Rule set version for this card. A new extraction creates a new version; an old version is never edited.",
        ge=1,
    )
    currency: Literal["INR"]
    reward_unit: RewardUnit = Field(
        ...,
        description="What the card pays. points: whole points. cashback: rupees; cap limits and bonus amounts are then written in rupees.",
    )
    earn: EarnPointsPerAmount | EarnPercent = Field(
        ..., description="Base earn rate for every purchase that is not excluded from earn."
    )
    accelerators: list[Accelerator] | None = Field(
        None,
        description="Better rates for purchases that match a condition. When several match, only the one with the largest bonus applies (ties: first in the list).",
    )
    caps: list[Cap] | None = Field(
        None,
        description="Limits per reset period, in the card's reward unit (points, or rupees of cashback). Cap scope: a cap named by an accelerator's cap applies only when that accelerator is the one chosen, and must not have its own when. Any other cap applies to every earning purchase its when matches; with no when it is global. (That a linked cap has no when is checked by the parser, because JSON Schema cannot compare keys across the document.)",
    )
    exclusions: list[Exclusion] | None = Field(
        None, description="Purchases removed from earn, from milestones, or from both."
    )
    milestones: list[Milestone] | None = Field(
        None, description="Spend over a period that unlocks a bonus, a voucher or a benefit."
    )
    redemption: list[RedemptionOption] | None = Field(
        None,
        description="Ways to redeem points. Required when reward_unit is points.",
        min_length=1,
    )
    fees: Fees | None = None
    points_validity_months: int | None = Field(
        None,
        description="How long points stay valid. Stored for expiry reminders; the engine ignores it.",
        ge=1,
    )
    not_modelled: list[NotModelledItem] | None = Field(
        None,
        description="Clauses the building blocks cannot express. Kept with their quote, shown as not calculated, and never computed.",
    )
