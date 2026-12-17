"""LLM cost in integer micro-dollars.

A price per million tokens times tokens is micro-dollars exactly.
"""

from decimal import ROUND_CEILING, Decimal

from app.extraction.config import Price

# Conservative characters-per-token for the budget's worst case: real text averages about 4,
# Indian numbers and rupee signs fewer, so 2 over-estimates the input on purpose.
CHARS_PER_TOKEN_WORST = 2


def cost_micros(
    price: Price, input_tokens: int, output_tokens: int, cache_read_tokens: int = 0
) -> int:
    total = (
        price.input * input_tokens
        + price.output * output_tokens
        + price.cache_read * cache_read_tokens
    )
    return int(total.to_integral_value(rounding=ROUND_CEILING))


def priciest(prices: dict[str, Price]) -> Price:
    """The highest prices of any model: what a refusal fallback could cost at most."""
    return Price(
        input=max(p.input for p in prices.values()),
        output=max(p.output for p in prices.values()),
        cache_read=max(p.cache_read for p in prices.values()),
    )


def worst_case_micros(prices: dict[str, Price], prompt_chars: int, max_tokens: int) -> int:
    input_tokens = -(-prompt_chars // CHARS_PER_TOKEN_WORST)
    return cost_micros(priciest(prices), input_tokens, max_tokens)


def to_usd(micros: int) -> Decimal:
    return Decimal(micros) / Decimal(1_000_000)
