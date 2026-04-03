from src.business import user_service


def test_masks_name_keeping_first_character() -> None:
    assert user_service._mask_for_field("firstName", "Lee") == "L**"


def test_masks_email_with_first_character_per_section_and_fixed_stars_preserving_case() -> None:
    assert user_service._mask_for_field("email", "John.Tan@Gmail.COM") == "J***@G***.COM"


def test_field_name_variants_remain_compatible() -> None:
    expected = "J***@G***.COM"
    assert user_service._mask_for_field("email", "John.Tan@Gmail.COM") == expected
    assert user_service._mask_for_field("EMAIL", "John.Tan@Gmail.COM") == expected


def test_masks_phone_keeping_last_four_digits() -> None:
    assert user_service._mask_for_field("phone", "6591234567") == "******4567"


def test_fully_redacts_address() -> None:
    assert user_service._mask_for_field("address", "123 Main Street") == "[REDACTED]"


def test_masks_date_of_birth_keeping_year_only() -> None:
    assert user_service._mask_for_field("dateOfBirth", "1999-04-21") == "1999-**-**"


def test_leaves_allowed_non_pii_fields_raw() -> None:
    assert user_service._mask_for_field("verificationStatus", "VERIFIED") == "VERIFIED"
    assert user_service._mask_for_field("city", "Singapore") == "Singapore"
    assert user_service._mask_for_field("clientId", "12345") == "12345"


def test_masks_postal_code_keeping_first_two_characters() -> None:
    assert user_service._mask_for_field("postalCode", "123456") == "12****"


def test_unknown_field_defaults_to_redacted() -> None:
    assert user_service._mask_for_field("role", "ADMIN") == "[REDACTED]"
