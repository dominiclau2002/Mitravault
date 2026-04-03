import handler


def test_masks_name_keeping_first_character() -> None:
    assert handler._mask_for_field("FIRST_NAME", "Lee") == "L**"


def test_masks_email_with_first_character_per_section_and_fixed_stars_preserving_case() -> None:
    assert handler._mask_for_field("EMAIL", "John.Tan@Gmail.COM") == "J***@G***.COM"


def test_field_name_variants_remain_compatible() -> None:
    expected = "J***@G***.COM"
    assert handler._mask_for_field(handler._normalize_field("email"), "John.Tan@Gmail.COM") == expected
    assert handler._mask_for_field(handler._normalize_field("EMAIL"), "John.Tan@Gmail.COM") == expected


def test_masks_phone_keeping_last_four_digits() -> None:
    assert handler._mask_for_field("PHONE", "6591234567") == "******4567"


def test_fully_redacts_address() -> None:
    assert handler._mask_for_field("ADDRESS", "123 Main Street") == "[REDACTED]"


def test_masks_date_of_birth_keeping_year_only() -> None:
    assert handler._mask_for_field("DATE_OF_BIRTH", "1999-04-21") == "1999-**-**"


def test_leaves_allowed_non_pii_fields_raw() -> None:
    assert handler._mask_for_field("VERIFICATION_STATUS", "VERIFIED") == "VERIFIED"
    assert handler._mask_for_field("CITY", "Singapore") == "Singapore"
    assert handler._mask_for_field("CLIENT_ID", "12345") == "12345"


def test_masks_postal_code_keeping_first_two_characters() -> None:
    assert handler._mask_for_field("POSTAL_CODE", "123456") == "12****"


def test_unknown_field_defaults_to_redacted() -> None:
    assert handler._mask_for_field("ROLE", "ADMIN") == "[REDACTED]"
