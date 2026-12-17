import copy

from app.evals.scoring import leaves, overall, pair, quote_found, score

EXPECTED = {
    "schema_version": 2,
    "card": "demo-bank-gold",
    "version": 1,
    "currency": "INR",
    "reward_unit": "points",
    "earn": {
        "key": "base",
        "type": "points_per_amount",
        "points": 4,
        "per_amount": 150,
        "rounding": "floor_per_txn",
    },
    "accelerators": [
        {
            "key": "dining-10x",
            "when": {"categories": ["dining"]},
            "earn": {"type": "multiplier", "factor": 10},
            "cap": "dining-cap",
        }
    ],
    "caps": [
        {
            "key": "dining-cap",
            "limit": 2500,
            "period": "statement_cycle",
            "applies_to": "bonus_only",
        }
    ],
    "exclusions": [
        {"key": "no-fuel", "when": {"categories": ["fuel", "rent"]}, "excludes_from": ["earn"]}
    ],
}
TEXT = "Earn 4 Reward Points per ₹150 spent.\nEarn 10X Reward Points on dining."


def test_identical_rule_sets_score_full_marks():
    s = score(
        EXPECTED,
        EXPECTED,
        [{"rule_key": "base", "quote": "Earn 4 Reward Points per ₹150 spent."}],
        [TEXT],
    )
    assert s.precision == s.recall == s.f1 == 1.0
    assert s.rule_recall == 1.0
    assert s.quote_match_rate == 1.0


def test_rule_keys_chosen_by_the_model_do_not_matter():
    predicted = copy.deepcopy(EXPECTED)
    predicted["accelerators"][0]["key"] = "dining-accelerator"
    predicted["accelerators"][0]["cap"] = "dining-bonus-limit"
    predicted["caps"][0]["key"] = "dining-bonus-limit"
    predicted["exclusions"][0]["when"]["categories"] = ["rent", "fuel"]  # order does not matter
    assert score(EXPECTED, predicted, [], [TEXT]).f1 == 1.0


def test_a_missing_accelerator_lowers_recall_not_precision():
    predicted = copy.deepcopy(EXPECTED)
    predicted["accelerators"] = []
    s = score(EXPECTED, predicted, [], [TEXT])
    assert s.precision == 1.0
    assert s.recall < 1.0
    assert s.found_rules == s.expected_rules - 1


def test_a_wrong_cap_limit_lowers_precision():
    predicted = copy.deepcopy(EXPECTED)
    predicted["caps"][0]["limit"] = 25000
    s = score(EXPECTED, predicted, [], [TEXT])
    assert s.precision < 1.0
    assert s.correct_fields == s.expected_fields - 1
    assert s.rule_recall == 1.0  # the cap is still found, its value is wrong


def test_numbers_compare_by_value():
    predicted = copy.deepcopy(EXPECTED)
    predicted["caps"][0]["limit"] = 2500.0
    assert score(EXPECTED, predicted, [], [TEXT]).f1 == 1.0


def test_a_changed_quote_lowers_the_quote_match_rate():
    citations = [
        {"rule_key": "base", "quote": "Earn 4 Reward Points per ₹150 spent."},
        {"rule_key": "dining-10x", "quote": "Earn 10x reward points on dining."},  # case changed
    ]
    assert score(EXPECTED, EXPECTED, citations, [TEXT]).quote_match_rate == 0.5


def test_quote_matching_collapses_whitespace_like_core():
    assert quote_found(["Earn 4\n  Reward Points"], "Earn 4 Reward  Points")
    assert not quote_found(["Earn 4 Reward Points"], "")


def test_pairing_needs_at_least_one_equal_field():
    assert pair([{"limit": 1}], [{"limit": 2}]) == []


def test_leaves_flatten_nested_rules():
    assert leaves(EXPECTED["accelerators"][0]) == {
        "when/categories": ("dining",),
        "earn/type": "multiplier",
        "earn/factor": leaves({"x": 10})["x"],
        "cap": "dining-cap",
    }


def test_overall_adds_up_counts():
    a = score(EXPECTED, EXPECTED, [], [TEXT])
    total = overall([a, a])
    assert total.expected_fields == 2 * a.expected_fields
    assert total.f1 == 1.0
