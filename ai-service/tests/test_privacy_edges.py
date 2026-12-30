from app.statements.masking import mask


def test_address_case_and_grouped_phone() -> None:
    assert (
        mask("12 PARK ROAD, +91 987-654-3210", address_lines=["12 Park Road"])
        == "[ADDRESS], [PHONE]"
    )
