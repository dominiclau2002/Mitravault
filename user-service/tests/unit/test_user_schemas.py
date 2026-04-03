import pytest
from pydantic import ValidationError

from src.models.user_schemas import CreateUserRequest


def test_create_user_request_rejects_missing_required_fields() -> None:
    with pytest.raises(ValidationError):
        CreateUserRequest(email="x@example.com", lastName="Doe", role="AGENT")


def test_create_user_request_rejects_wrong_field_types() -> None:
    with pytest.raises(ValidationError):
        CreateUserRequest(email=123, firstName="Jane", lastName="Doe", role="AGENT")


def test_create_user_request_rejects_unknown_fields() -> None:
    with pytest.raises(ValidationError):
        CreateUserRequest(
            email="x@example.com",
            firstName="Jane",
            lastName="Doe",
            role="AGENT",
            department="retail",
        )


def test_create_user_request_rejects_blank_essential_fields() -> None:
    with pytest.raises(ValidationError):
        CreateUserRequest(email="x@example.com", firstName="   ", lastName="Doe", role="AGENT")
