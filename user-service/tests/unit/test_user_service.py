import pytest
import json
from unittest.mock import MagicMock
from datetime import datetime, timezone, timedelta
from fastapi import HTTPException
from src.models.user_entity import UserRole, UserStatus, User
from src.models.user_schemas import CreateUserRequest, UpdateUserRequest, ChangeRoleRequest, TokenClaims
from src.business import user_service
from src.repository import user_repo


def _caller(role: UserRole, user_id: str = "caller-id") -> TokenClaims:
    return TokenClaims(userId=user_id, role=role)


def _create_agent(email: str = "agent@example.com") -> str:
    """Helper: creates an AGENT via admin caller; returns userId."""
    caller = _caller(UserRole.ADMIN)
    body = CreateUserRequest(email=email, firstName="Test", lastName="Agent", role=UserRole.AGENT)
    resp = user_service.create_user(body, caller)
    return resp.userId


def _seed_root_admin(user_id: str = "root-id") -> None:
    """Helper: writes a ROOT_ADMIN directly to DynamoDB, bypassing the API."""
    now = datetime.now(timezone.utc).isoformat()
    root = User(
        userId=user_id, email="root@example.com", firstName="Root", lastName="Admin",
        role=UserRole.ROOT_ADMIN, status=UserStatus.ACTIVE,
        createdAt=now, updatedAt=now,
    )
    user_repo.create(root)


def test_create_agent_as_root_admin_forbidden(dynamodb_table: None) -> None:
    caller = _caller(UserRole.ROOT_ADMIN)
    body = CreateUserRequest(email="agent@example.com", firstName="Bob", lastName="Lee", role=UserRole.AGENT)
    with pytest.raises(HTTPException) as exc:
        user_service.create_user(body, caller)
    assert exc.value.status_code == 403


def test_create_admin_as_root_admin(dynamodb_table: None) -> None:
    caller = _caller(UserRole.ROOT_ADMIN)
    body = CreateUserRequest(email="admin@example.com", firstName="A", lastName="B", role=UserRole.ADMIN)
    resp = user_service.create_user(body, caller)
    assert resp.role == UserRole.ADMIN
    stored = user_repo.get_by_id(resp.userId)
    assert stored is not None
    assert stored.createdByUserId == caller.userId


def test_list_managed_agent_ids_scoped_to_creator(dynamodb_table: None) -> None:
    admin_a = _caller(UserRole.ADMIN, user_id="admin-a")
    admin_b = _caller(UserRole.ADMIN, user_id="admin-b")
    r1 = user_service.create_user(
        CreateUserRequest(email="a1@example.com", firstName="A", lastName="One", role=UserRole.AGENT),
        admin_a,
    )
    r2 = user_service.create_user(
        CreateUserRequest(email="b1@example.com", firstName="B", lastName="Two", role=UserRole.AGENT),
        admin_b,
    )
    out_a = user_service.list_managed_agent_ids(admin_a)
    assert r1.userId in out_a.agentIds
    assert r2.userId not in out_a.agentIds


def test_list_managed_agent_ids_forbidden_for_root(dynamodb_table: None) -> None:
    with pytest.raises(HTTPException) as exc:
        user_service.list_managed_agent_ids(_caller(UserRole.ROOT_ADMIN))
    assert exc.value.status_code == 403


def test_create_agent_as_admin(dynamodb_table: None) -> None:
    caller = _caller(UserRole.ADMIN)
    body = CreateUserRequest(email="agent@example.com", firstName="X", lastName="Y", role=UserRole.AGENT)
    resp = user_service.create_user(body, caller)
    assert resp.role == UserRole.AGENT
    stored = user_repo.get_by_id(resp.userId)
    assert stored is not None
    assert stored.createdByUserId == caller.userId


def test_create_admin_as_admin_forbidden(dynamodb_table: None) -> None:
    caller = _caller(UserRole.ADMIN)
    body = CreateUserRequest(email="admin2@example.com", firstName="X", lastName="Y", role=UserRole.ADMIN)
    with pytest.raises(HTTPException) as exc:
        user_service.create_user(body, caller)
    assert exc.value.status_code == 403


def test_create_user_forbidden_for_agent(dynamodb_table: None) -> None:
    caller = _caller(UserRole.AGENT)
    body = CreateUserRequest(email="x@example.com", firstName="X", lastName="Y", role=UserRole.AGENT)
    with pytest.raises(HTTPException) as exc:
        user_service.create_user(body, caller)
    assert exc.value.status_code == 403


def test_create_user_duplicate_email(dynamodb_table: None) -> None:
    _create_agent("dup@example.com")
    caller = _caller(UserRole.ADMIN)
    body = CreateUserRequest(email="dup@example.com", firstName="X", lastName="Y", role=UserRole.AGENT)
    with pytest.raises(HTTPException) as exc:
        user_service.create_user(body, caller)
    assert exc.value.status_code == 409


def test_publish_user_audit_log_masks_email_change(dynamodb_table: None, monkeypatch: pytest.MonkeyPatch) -> None:
    sqs = MagicMock()
    monkeypatch.setenv("LOG_SQS_QUEUE_URL", "https://example.com/logs")
    monkeypatch.setattr(user_service, "_get_logging_sqs", lambda: sqs)

    caller = _caller(UserRole.ADMIN, user_id="admin-1")
    body = CreateUserRequest(email="agent.audit@example.com", firstName="Audit", lastName="Agent", role=UserRole.AGENT)
    user_service.create_user(body, caller)

    assert sqs.send_message.call_count == 1
    sent_body = json.loads(sqs.send_message.call_args.kwargs["MessageBody"])
    email_change = next(c for c in sent_body["changes"] if c["field"] == "email")
    assert email_change["after"] != "agent.audit@example.com"
    assert "agent.audit@example.com" not in json.dumps(sent_body["changes"])


def test_create_user_log_does_not_include_raw_email(dynamodb_table: None, caplog: pytest.LogCaptureFixture) -> None:
    caller = _caller(UserRole.ADMIN, user_id="admin-1")
    body = CreateUserRequest(email="private.user@example.com", firstName="Private", lastName="User", role=UserRole.AGENT)

    with caplog.at_level("INFO"):
        user_service.create_user(body, caller)

    combined = " | ".join(caplog.messages)
    assert "private.user@example.com" not in combined
    assert "service=user-service operation=create_user" in combined


def test_get_user_as_admin(dynamodb_table: None) -> None:
    uid = _create_agent()
    resp = user_service.get_user(uid, _caller(UserRole.ADMIN))
    assert resp.userId == uid


def test_get_user_self_as_agent(dynamodb_table: None) -> None:
    uid = _create_agent()
    resp = user_service.get_user(uid, _caller(UserRole.AGENT, user_id=uid))
    assert resp.userId == uid


def test_get_user_other_as_agent_forbidden(dynamodb_table: None) -> None:
    uid = _create_agent()
    with pytest.raises(HTTPException) as exc:
        user_service.get_user(uid, _caller(UserRole.AGENT, user_id="different-id"))
    assert exc.value.status_code == 403


def test_get_user_not_found(dynamodb_table: None) -> None:
    with pytest.raises(HTTPException) as exc:
        user_service.get_user("ghost", _caller(UserRole.ADMIN))
    assert exc.value.status_code == 404


def test_get_user_malformed_record_returns_500(dynamodb_table: None) -> None:
    table = user_repo._get_table()
    table.put_item(Item={"userId": "broken-1", "email": "broken@example.com"})
    with pytest.raises(HTTPException) as exc:
        user_service.get_user("broken-1", _caller(UserRole.ADMIN))
    assert exc.value.status_code == 500


def test_get_root_admin_as_admin_forbidden(dynamodb_table: None) -> None:
    _seed_root_admin()
    with pytest.raises(HTTPException) as exc:
        user_service.get_user("root-id", _caller(UserRole.ADMIN))
    assert exc.value.status_code == 403


def test_get_root_admin_as_root_admin(dynamodb_table: None) -> None:
    _seed_root_admin()
    resp = user_service.get_user("root-id", _caller(UserRole.ROOT_ADMIN))
    assert resp.userId == "root-id"


def test_list_users_as_admin(dynamodb_table: None) -> None:
    _create_agent("a@example.com")
    _create_agent("b@example.com")
    users = user_service.list_users(_caller(UserRole.ADMIN))
    assert len(users) == 2


def test_list_users_forbidden_for_agent(dynamodb_table: None) -> None:
    with pytest.raises(HTTPException) as exc:
        user_service.list_users(_caller(UserRole.AGENT))
    assert exc.value.status_code == 403


def test_list_users_malformed_record_returns_500(dynamodb_table: None) -> None:
    table = user_repo._get_table()
    now = datetime.now(timezone.utc).isoformat()
    table.put_item(
        Item={
            "userId": "ok-agent",
            "email": "ok@example.com",
            "firstName": "Ok",
            "lastName": "Agent",
            "role": "AGENT",
            "status": "ACTIVE",
            "createdAt": now,
            "updatedAt": now,
            "ttl": int((datetime.now(timezone.utc) + timedelta(days=730)).timestamp()),
        }
    )
    table.put_item(Item={"userId": "broken-2", "email": "broken2@example.com", "role": "AGENT"})
    with pytest.raises(HTTPException) as exc:
        user_service.list_users(_caller(UserRole.ADMIN))
    assert exc.value.status_code == 500


def test_update_user_name(dynamodb_table: None) -> None:
    uid = _create_agent()
    body = UpdateUserRequest(firstName="Updated")
    resp = user_service.update_user(uid, body, _caller(UserRole.ADMIN))
    assert resp.firstName == "Updated"


def test_update_user_role_field_ignored(dynamodb_table: None) -> None:
    """Role field is not in UpdateUserRequest — the model itself prevents it."""
    uid = _create_agent()
    body = UpdateUserRequest(firstName="New")
    resp = user_service.update_user(uid, body, _caller(UserRole.ADMIN))
    assert resp.role == UserRole.AGENT  # unchanged


def test_change_role_root_admin_only(dynamodb_table: None) -> None:
    uid = _create_agent()
    body = ChangeRoleRequest(role=UserRole.ADMIN)
    with pytest.raises(HTTPException) as exc:
        user_service.change_role(uid, body, _caller(UserRole.ADMIN))
    assert exc.value.status_code == 403


def test_change_role_success(dynamodb_table: None) -> None:
    uid = _create_agent()
    body = ChangeRoleRequest(role=UserRole.ADMIN)
    resp = user_service.change_role(uid, body, _caller(UserRole.ROOT_ADMIN))
    assert resp.role == UserRole.ADMIN


def test_disable_user(dynamodb_table: None) -> None:
    uid = _create_agent()
    resp = user_service.disable_user(uid, _caller(UserRole.ADMIN))
    assert resp.status == UserStatus.DISABLED


def test_enable_user(dynamodb_table: None) -> None:
    uid = _create_agent()
    user_service.disable_user(uid, _caller(UserRole.ADMIN))
    resp = user_service.enable_user(uid, _caller(UserRole.ADMIN))
    assert resp.status == UserStatus.ACTIVE


def test_delete_user(dynamodb_table: None) -> None:
    uid = _create_agent()
    user_service.delete_user(uid, _caller(UserRole.ADMIN))
    with pytest.raises(HTTPException) as exc:
        user_service.get_user(uid, _caller(UserRole.ADMIN))
    assert exc.value.status_code == 404


def test_cannot_disable_root_admin(dynamodb_table: None) -> None:
    _seed_root_admin()
    with pytest.raises(HTTPException) as exc:
        user_service.disable_user("root-id", _caller(UserRole.ADMIN))
    assert exc.value.status_code == 403


def test_cannot_delete_root_admin(dynamodb_table: None) -> None:
    _seed_root_admin()
    with pytest.raises(HTTPException) as exc:
        user_service.delete_user("root-id", _caller(UserRole.ADMIN))
    assert exc.value.status_code == 403


def _seed_admin(user_id: str = "admin-id", email: str = "admin@example.com") -> None:
    """Helper: writes an ADMIN directly to DynamoDB, bypassing the API."""
    now = datetime.now(timezone.utc).isoformat()
    admin = User(
        userId=user_id, email=email, firstName="Test", lastName="Admin",
        role=UserRole.ADMIN, status=UserStatus.ACTIVE,
        createdAt=now, updatedAt=now,
    )
    user_repo.create(admin)


# ── _guard_caller_scope: ADMIN cannot mutate another ADMIN ────────────────────

def test_update_admin_as_admin_forbidden(dynamodb_table: None) -> None:
    _seed_admin()
    body = UpdateUserRequest(firstName="Hacked")
    with pytest.raises(HTTPException) as exc:
        user_service.update_user("admin-id", body, _caller(UserRole.ADMIN))
    assert exc.value.status_code == 403


def test_disable_admin_as_admin_forbidden(dynamodb_table: None) -> None:
    _seed_admin()
    with pytest.raises(HTTPException) as exc:
        user_service.disable_user("admin-id", _caller(UserRole.ADMIN))
    assert exc.value.status_code == 403


def test_enable_admin_as_admin_forbidden(dynamodb_table: None) -> None:
    _seed_admin()
    with pytest.raises(HTTPException) as exc:
        user_service.enable_user("admin-id", _caller(UserRole.ADMIN))
    assert exc.value.status_code == 403


def test_delete_admin_as_admin_forbidden(dynamodb_table: None) -> None:
    _seed_admin()
    with pytest.raises(HTTPException) as exc:
        user_service.delete_user("admin-id", _caller(UserRole.ADMIN))
    assert exc.value.status_code == 403


def test_reset_password_admin_as_admin_forbidden(dynamodb_table: None) -> None:
    _seed_admin()
    with pytest.raises(HTTPException) as exc:
        user_service.reset_password("admin-id", _caller(UserRole.ADMIN))
    assert exc.value.status_code == 403


# ── _guard_caller_scope: ROOT_ADMIN cannot mutate an AGENT ───────────────────

def test_update_agent_as_root_admin_forbidden(dynamodb_table: None) -> None:
    uid = _create_agent()
    body = UpdateUserRequest(firstName="Hacked")
    with pytest.raises(HTTPException) as exc:
        user_service.update_user(uid, body, _caller(UserRole.ROOT_ADMIN))
    assert exc.value.status_code == 403


def test_disable_agent_as_root_admin_forbidden(dynamodb_table: None) -> None:
    uid = _create_agent()
    with pytest.raises(HTTPException) as exc:
        user_service.disable_user(uid, _caller(UserRole.ROOT_ADMIN))
    assert exc.value.status_code == 403


def test_enable_agent_as_root_admin_forbidden(dynamodb_table: None) -> None:
    uid = _create_agent()
    with pytest.raises(HTTPException) as exc:
        user_service.enable_user(uid, _caller(UserRole.ROOT_ADMIN))
    assert exc.value.status_code == 403


def test_delete_agent_as_root_admin_forbidden(dynamodb_table: None) -> None:
    uid = _create_agent()
    with pytest.raises(HTTPException) as exc:
        user_service.delete_user(uid, _caller(UserRole.ROOT_ADMIN))
    assert exc.value.status_code == 403


def test_reset_password_agent_as_root_admin_forbidden(dynamodb_table: None) -> None:
    uid = _create_agent()
    with pytest.raises(HTTPException) as exc:
        user_service.reset_password(uid, _caller(UserRole.ROOT_ADMIN))
    assert exc.value.status_code == 403
