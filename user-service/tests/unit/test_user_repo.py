import pytest
from datetime import datetime, timezone, timedelta
from src.models.user_entity import User, UserRole, UserStatus
from src.repository import user_repo


def _sample_user(user_id: str = "u1", email: str = "alice@example.com") -> User:
    now = datetime.now(timezone.utc).isoformat()
    return User(
        userId=user_id,
        email=email,
        firstName="Alice",
        lastName="Smith",
        role=UserRole.AGENT,
        status=UserStatus.ACTIVE,
        createdAt=now,
        updatedAt=now,
        ttl=int((datetime.now(timezone.utc) + timedelta(days=730)).timestamp()),
    )


def test_create_and_get_by_id(dynamodb_table: None) -> None:
    user = _sample_user()
    user_repo.create(user)
    fetched = user_repo.get_by_id("u1")
    assert fetched is not None
    assert fetched.email == "alice@example.com"
    assert fetched.role == UserRole.AGENT


def test_get_by_id_not_found(dynamodb_table: None) -> None:
    assert user_repo.get_by_id("nonexistent") is None


def test_get_by_email(dynamodb_table: None) -> None:
    user_repo.create(_sample_user())
    fetched = user_repo.get_by_email("alice@example.com")
    assert fetched is not None
    assert fetched.userId == "u1"


def test_get_by_email_not_found(dynamodb_table: None) -> None:
    assert user_repo.get_by_email("nobody@example.com") is None


def test_get_all(dynamodb_table: None) -> None:
    user_repo.create(_sample_user("u1", "a@example.com"))
    user_repo.create(_sample_user("u2", "b@example.com"))
    all_users = user_repo.get_all()
    assert len(all_users) == 2


def test_get_by_id_raises_on_missing_essential_fields(dynamodb_table: None) -> None:
    table = user_repo._get_table()
    table.put_item(Item={"userId": "u-missing", "email": "missing@example.com"})

    with pytest.raises(user_repo.DataIntegrityError):
        user_repo.get_by_id("u-missing")


def test_get_all_raises_on_invalid_essential_fields(dynamodb_table: None) -> None:
    table = user_repo._get_table()
    table.put_item(
        Item={
            "userId": "u-invalid",
            "email": "invalid@example.com",
            "role": "NOT_A_ROLE",
            "status": "NOT_A_STATUS",
            "ttl": "bad-ttl",
        }
    )

    with pytest.raises(user_repo.DataIntegrityError):
        user_repo.get_all()


def test_update(dynamodb_table: None) -> None:
    user_repo.create(_sample_user())
    updated = user_repo.update("u1", {"firstName": "Alicia", "updatedAt": "2025-01-01T00:00:00+00:00"})
    assert updated is not None
    assert updated.firstName == "Alicia"


def test_delete_existing(dynamodb_table: None) -> None:
    user_repo.create(_sample_user())
    result = user_repo.delete("u1")
    assert result is True
    assert user_repo.get_by_id("u1") is None


def test_delete_nonexistent(dynamodb_table: None) -> None:
    result = user_repo.delete("ghost")
    assert result is False


def test_list_agent_ids_created_by(dynamodb_table: None) -> None:
    now = datetime.now(timezone.utc).isoformat()
    ttl = int((datetime.now(timezone.utc) + timedelta(days=730)).timestamp())
    admin_id = "admin-1"
    user_repo.create(
        User(
            userId=admin_id,
            email="adm@example.com",
            firstName="A",
            lastName="D",
            role=UserRole.ADMIN,
            status=UserStatus.ACTIVE,
            createdAt=now,
            updatedAt=now,
            ttl=ttl,
        )
    )
    user_repo.create(
        User(
            userId="ag1",
            email="a1@example.com",
            firstName="A",
            lastName="G",
            role=UserRole.AGENT,
            status=UserStatus.ACTIVE,
            createdAt=now,
            updatedAt=now,
            ttl=ttl,
            createdByUserId=admin_id,
        )
    )
    user_repo.create(
        User(
            userId="ag2",
            email="a2@example.com",
            firstName="B",
            lastName="G",
            role=UserRole.AGENT,
            status=UserStatus.ACTIVE,
            createdAt=now,
            updatedAt=now,
            ttl=ttl,
            createdByUserId="other-admin",
        )
    )
    ids = user_repo.list_agent_ids_created_by(admin_id)
    assert set(ids) == {"ag1"}
