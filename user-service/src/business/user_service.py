import json
import logging
import os
import secrets
import string
import uuid
from datetime import datetime, timezone
from typing import Any, Callable, TypeVar

import boto3
from botocore.exceptions import ClientError
from fastapi import HTTPException

_log = logging.getLogger(__name__)

from src.models.user_entity import User, UserRole, UserStatus
from src.models.user_schemas import (
    CreateUserRequest,
    UpdateUserRequest,
    ChangeRoleRequest,
    UserResponse,
    ManagedAgentIdsResponse,
    TokenClaims,
)
from src.repository import user_repo
from src import config

# GDPR Article 5: retain user profiles for 2 years
_RETENTION_YEARS = 2
T = TypeVar("T")
_REDACTED = "[REDACTED]"
_PASSTHROUGH_FIELDS = {
    "GENDER",
    "COUNTRY",
    "STATE",
    "CITY",
    "VERIFICATION_STATUS",
    "AGENT_ID",
    "CLIENT_ID",
}


def _now_iso() -> str:
    return datetime.now(timezone.utc).isoformat()


def _require_roles(caller: TokenClaims, *allowed: UserRole) -> None:
    if caller.role not in allowed:
        raise HTTPException(status_code=403, detail="Insufficient permissions")


def _get_or_404(user_id: str) -> User:
    user = _repo_call_or_500(f"get_by_id user_id={user_id}", lambda: user_repo.get_by_id(user_id))
    if not user:
        raise HTTPException(status_code=404, detail="User not found")
    return user


def _guard_caller_scope(caller: TokenClaims, target: User, action: str) -> None:
    """Enforce one-level-down rule: ROOT_ADMIN may only mutate ADMINs, ADMIN may only mutate AGENTs."""
    if caller.role == UserRole.ROOT_ADMIN and target.role != UserRole.ADMIN:
        raise HTTPException(status_code=403, detail=f"Root admins can only {action} admins")
    if caller.role == UserRole.ADMIN and target.role != UserRole.AGENT:
        raise HTTPException(status_code=403, detail=f"Admins can only {action} agents")




def _repo_call_or_500(operation: str, call: Callable[[], T]) -> T:
    try:
        return call()
    except user_repo.DataIntegrityError as exc:
        _log.exception("Repository data integrity error during %s: %s", operation, exc)
        raise HTTPException(status_code=500, detail="Data integrity error in user records")


def _generate_temp_password() -> str:
    """
    Local-dev only password generator.
    Real Cognito environments should rely on Cognito-generated invite/reset flows.
    """
    alphabet = string.ascii_letters + string.digits + "!@#$"
    return "".join(secrets.choice(alphabet) for _ in range(12)) + "A1!"


def _mask_email(value: Any) -> str:
    text = str(value).strip()
    if "@" not in text:
        return _REDACTED
    local, domain = text.split("@", 1)
    if not local or "." not in domain:
        return _REDACTED
    domain_label, _, tld = domain.rpartition(".")
    if not domain_label or not tld:
        return _REDACTED
    return f"{local[0]}***@{domain_label[0]}***.{tld}"


def _mask_phone(value: Any) -> str:
    digits = "".join(ch for ch in str(value) if ch.isdigit())
    if not digits:
        return _REDACTED
    if len(digits) <= 4:
        return "*" * len(digits)
    return "*" * (len(digits) - 4) + digits[-4:]


def _mask_postal_code(value: Any) -> str:
    text = str(value).strip()
    if len(text) <= 2:
        return "*" * len(text)
    return text[:2] + ("*" * (len(text) - 2))


def _mask_name(value: Any) -> str:
    text = str(value).strip()
    if not text:
        return text
    return text[0] + ("*" * (len(text) - 1))


def _mask_dob(value: Any) -> str:
    text = str(value).strip()
    try:
        parsed = datetime.fromisoformat(text).date()
        return f"{parsed.year}-**-**"
    except Exception:
        return _REDACTED


def _mask_for_field(field: str, raw_value: Any) -> Any:
    if raw_value is None:
        return None
    value = str(raw_value)
    if value.strip() == "":
        return value

    normalized = _normalize_field(field)
    if normalized is None:
        return _REDACTED
    if normalized in {"FIRST_NAME", "LAST_NAME", "NAME"}:
        return _mask_name(value)
    if normalized == "EMAIL":
        return _mask_email(value)
    if normalized in {"PHONE", "PHONE_NUMBER"}:
        return _mask_phone(value)
    if normalized == "ADDRESS":
        return _REDACTED
    if normalized in {"DATE_OF_BIRTH", "DOB"}:
        return _mask_dob(value)
    if normalized == "POSTAL_CODE":
        return _mask_postal_code(value)
    if normalized in _PASSTHROUGH_FIELDS:
        return value
    return _REDACTED


def _normalize_field(field: Any) -> str | None:
    if field is None:
        return None
    key = str(field).strip()
    if not key:
        return None
    compact = key.replace("-", "").replace("_", "").replace(" ", "").lower()
    lookup = {
        "firstname": "FIRST_NAME",
        "lastname": "LAST_NAME",
        "name": "NAME",
        "email": "EMAIL",
        "phone": "PHONE",
        "phonenumber": "PHONE_NUMBER",
        "address": "ADDRESS",
        "dateofbirth": "DATE_OF_BIRTH",
        "dob": "DOB",
        "postalcode": "POSTAL_CODE",
        "gender": "GENDER",
        "country": "COUNTRY",
        "state": "STATE",
        "city": "CITY",
        "verificationstatus": "VERIFICATION_STATUS",
        "agentid": "AGENT_ID",
        "clientid": "CLIENT_ID",
    }
    return lookup.get(compact)


def _sanitized_change(field: str, before: Any, after: Any) -> dict[str, Any]:
    return {
        "field": field,
        "before": _mask_for_field(field, before),
        "after": _mask_for_field(field, after),
    }


# ── Cognito helpers ───────────────────────────────────────────────────────────

def _get_cognito() -> Any:
    """
    Returns a boto3 cognito-idp client.
    - In Docker (local dev): points to moto-server via COGNITO_ENDPOINT env var.
    - In Lambda (production): COGNITO_ENDPOINT is unset; boto3 uses the real AWS
      endpoint and resolves credentials from the Lambda execution role.
    """
    endpoint = os.environ.get("COGNITO_ENDPOINT", "")
    kwargs: dict = {
        "region_name": os.environ.get("AWS_REGION", config.AWS_REGION),
    }
    if endpoint:
        # Local dev — moto-server requires explicit fake credentials
        kwargs["endpoint_url"] = endpoint
        kwargs["aws_access_key_id"] = "test"
        kwargs["aws_secret_access_key"] = "test"
    return boto3.client("cognito-idp", **kwargs)


def _get_sqs() -> Any:
    """
    Returns a boto3 SQS client.
    - In Docker (local dev): points to LocalStack via SQS_ENDPOINT env var.
    - In Lambda (production): SQS_ENDPOINT is unset; boto3 uses real AWS.
    """
    endpoint = os.environ.get("SQS_ENDPOINT", config.SQS_ENDPOINT)
    # SQS_REGION allows the SQS region to differ from AWS_REGION (e.g. when
    # client-service's LocalStack uses ap-southeast-1 but user-service defaults us-east-1).
    sqs_region = os.environ.get("SQS_REGION") or os.environ.get("AWS_REGION", config.AWS_REGION)
    kwargs: dict = {"region_name": sqs_region}
    if endpoint:
        kwargs["endpoint_url"] = endpoint
        kwargs["aws_access_key_id"] = "test"
        kwargs["aws_secret_access_key"] = "test"
    return boto3.client("sqs", **kwargs)


def _get_logging_sqs() -> Any:
    """
    SQS client for the shared logging queue consumed by logging-lambda.
    Reuses the same endpoint/region strategy as _get_sqs.
    """
    endpoint = os.environ.get("SQS_ENDPOINT", config.SQS_ENDPOINT)
    sqs_region = os.environ.get("SQS_REGION") or os.environ.get("AWS_REGION", config.AWS_REGION)
    kwargs: dict = {"region_name": sqs_region}
    if endpoint:
        kwargs["endpoint_url"] = endpoint
        kwargs["aws_access_key_id"] = "test"
        kwargs["aws_secret_access_key"] = "test"
    return boto3.client("sqs", **kwargs)


def _publish_user_audit_log(
    *,
    actor_user_id: str,
    actor_role: UserRole,
    target_user: User,
    crud_type: str,
) -> None:
    """
    Best-effort audit log for ROOT_ADMIN / ADMIN actions on users.
    Publishes to the shared logging SQS queue consumed by logging-lambda.
    """
    queue_url = os.environ.get("LOG_SQS_QUEUE_URL", "")
    if not queue_url:
        _log.warning("LOG_SQS_QUEUE_URL not configured — skipping user audit log")
        return

    now = _now_iso()

    try:
        sqs = _get_logging_sqs()
        sqs.send_message(
            QueueUrl=queue_url,
            MessageBody=json.dumps(
                {
                    "id": str(uuid.uuid4()),
                    "crudType": crud_type,
                    "changes": [
                        _sanitized_change("email", None, target_user.email),
                        _sanitized_change("role", None, target_user.role.value),
                    ],
                    "agentId": actor_user_id,
                    "clientId": target_user.userId,
                    "eventTimestamp": now,
                    "entityType": "ADMIN" if target_user.role == UserRole.ADMIN else "AGENT",
                    "userId": target_user.userId,
                    "adminId": actor_user_id,
                }
            ),
        )
        _log.info("Published user audit log for user_id=%s actor=%s", target_user.userId, actor_user_id)
    except Exception as exc:
        _log.warning("Failed to publish user audit log for user %s: %s", target_user.userId, exc)


def _publish_reassignment_event(disabled_agent_id: str, caller_id: str) -> None:
    """
    Publishes an AgentDisabledReassignmentEvent to SQS so the client service
    can reassign all clients that belonged to the disabled agent.
    Skips silently if no queue URL is configured or no active agents exist.
    """
    queue_url = os.environ.get("REASSIGNMENT_SQS_QUEUE_URL", config.REASSIGNMENT_SQS_QUEUE_URL)
    if not queue_url:
        _log.warning("REASSIGNMENT_SQS_QUEUE_URL not configured — skipping reassignment event publish")
        return

    # get all other active agents as possible replacement agents
    try:
        active_agents = user_repo.get_active_agents()
    except user_repo.DataIntegrityError as exc:
        _log.exception(
            "Repository data integrity error while preparing reassignment for disabled_agent_id=%s: %s",
            disabled_agent_id,
            exc,
        )
        return
    replacements = [u for u in active_agents if u.userId != disabled_agent_id]

    if not replacements:
        _log.warning(
            "No active agents available to reassign clients from disabled agent %s — "
            "clients will remain orphaned until a new agent is enabled",
            disabled_agent_id,
        )
        return

    replacement_ids = [u.userId for u in replacements]
    # agentEmails: agentId -> agent_email so client-service can notify agents by email
    agent_emails = {u.userId: u.email for u in replacements}

    event = {
        "eventId": str(uuid.uuid4()),
        "disabledAgentId": disabled_agent_id,
        "replacementAgentIds": replacement_ids,
        "agentEmails": agent_emails,
        "changedBy": caller_id,
        "changeReason": "agent_disabled",
        "occurredAt": _now_iso(),
    }
    try:
        sqs = _get_sqs()
        sqs.send_message(QueueUrl=queue_url, MessageBody=json.dumps(event))
        _log.info(
            "Published reassignment event: eventId=%s disabledAgentId=%s replacementCount=%d",
            event["eventId"], disabled_agent_id, len(replacement_ids),
        )
    except Exception as e:
        # Log but do not fail the disable operation — SQS is best-effort here.
        _log.error("Failed to publish reassignment event for agent %s: %s", disabled_agent_id, e)


def _get_pool_id() -> str:
    """
    Read pool ID at call time (not at import time) so the unit test fixture
    can override COGNITO_USER_POOL_ID after moto creates the pool, and
    start.sh can export it before uvicorn starts.
    """
    return os.environ.get("COGNITO_USER_POOL_ID", config.COGNITO_USER_POOL_ID)


# ── Service functions ─────────────────────────────────────────────────────────

def create_user(body: CreateUserRequest, caller: TokenClaims) -> UserResponse:
    _log.info("create_user role=%s caller=%s service=user-service operation=create_user", body.role, caller.userId)
    _require_roles(caller, UserRole.ROOT_ADMIN, UserRole.ADMIN)

    # ROOT_ADMIN can only create ADMINs
    if caller.role == UserRole.ROOT_ADMIN and body.role != UserRole.ADMIN:
        raise HTTPException(status_code=403, detail="Root admins can only create admins")

    # ADMIN can only create AGENTs
    if caller.role == UserRole.ADMIN and body.role != UserRole.AGENT:
        raise HTTPException(status_code=403, detail="Admins can only create agents")

    if _repo_call_or_500("get_by_email", lambda: user_repo.get_by_email(body.email)):
        raise HTTPException(status_code=409, detail="Email already in use")

    # ── Cognito: create identity + assign role group ──────────────────────────
    cognito = _get_cognito()
    pool_id = _get_pool_id()
    try:
        create_args = {
            "UserPoolId": pool_id,
            "Username": body.email,
            "UserAttributes": [
                {"Name": "email", "Value": body.email},
                {"Name": "email_verified", "Value": "true"},
            ],
        }
        if os.environ.get("COGNITO_ENDPOINT"):
            # Local dev (moto/localstack): no built-in email delivery.
            create_args["MessageAction"] = "SUPPRESS"
        else:
            # Production: Cognito sends invite email with a temporary password.
            create_args["DesiredDeliveryMediums"] = ["EMAIL"]

        cog_response = cognito.admin_create_user(**create_args)
    except ClientError as e:
        code = e.response["Error"]["Code"]
        if code == "UsernameExistsException":
            raise HTTPException(status_code=409, detail="Email already in use")
        raise HTTPException(status_code=500, detail=f"Cognito error: {code}")

    # Use the Cognito-generated sub as userId so DynamoDB and Cognito stay in sync
    attrs = {a["Name"]: a["Value"] for a in cog_response["User"]["Attributes"]}
    user_id: str = attrs.get("sub", str(uuid.uuid4()))

    cognito.admin_add_user_to_group(
        UserPoolId=pool_id,
        Username=body.email,
        GroupName=body.role.value,
    )

    # ── Cognito: set a temporary password so the user can log in ─────────────
    if os.environ.get("COGNITO_ENDPOINT"):
        # Local dev (moto/localstack): set an explicit temporary password.
        cognito.admin_set_user_password(
            UserPoolId=pool_id,
            Username=body.email,
            Password=_generate_temp_password(),
            Permanent=False,
        )

    # ── DynamoDB: store profile ───────────────────────────────────────────────
    now = _now_iso()
    user = User(
        userId=user_id,
        email=body.email,
        firstName=body.firstName,
        lastName=body.lastName,
        role=body.role,
        status=UserStatus.ACTIVE,
        createdAt=now,
        updatedAt=now,
        createdByUserId=caller.userId,
    )
    user_repo.create(user)
    _publish_user_audit_log(
        actor_user_id=caller.userId,
        actor_role=caller.role,
        target_user=user,
        crud_type="CREATE",
    )
    return UserResponse.from_user(user)


def get_user(user_id: str, caller: TokenClaims) -> UserResponse:
    _log.info("get_user user_id=%s caller=%s", user_id, caller.userId)
    user = _get_or_404(user_id)

    if caller.role == UserRole.AGENT and caller.userId != user_id:
        raise HTTPException(status_code=403, detail="Agents can only view their own profile")
    if caller.role == UserRole.ADMIN and user.role == UserRole.ROOT_ADMIN:
        raise HTTPException(status_code=403, detail="Insufficient permissions")

    return UserResponse.from_user(user)


def list_managed_agent_ids(caller: TokenClaims) -> ManagedAgentIdsResponse:
    _log.info("list_managed_agent_ids caller=%s", caller.userId)
    _require_roles(caller, UserRole.ADMIN)
    ids = user_repo.list_agent_ids_created_by(caller.userId)
    return ManagedAgentIdsResponse(agentIds=ids)


def list_users(caller: TokenClaims) -> list[UserResponse]:
    _log.info("list_users caller=%s", caller.userId)
    _require_roles(caller, UserRole.ADMIN, UserRole.ROOT_ADMIN)
    users = _repo_call_or_500("get_all users", user_repo.get_all)
    if caller.role == UserRole.ROOT_ADMIN:
        # ROOT_ADMIN manages ADMINs only
        users = [u for u in users if u.role == UserRole.ADMIN]
    elif caller.role == UserRole.ADMIN:
        # ADMIN manages AGENTs only
        users = [u for u in users if u.role == UserRole.AGENT]
    return [UserResponse.from_user(u) for u in users]


def update_user(user_id: str, body: UpdateUserRequest, caller: TokenClaims) -> UserResponse:
    _log.info("update_user user_id=%s caller=%s", user_id, caller.userId)
    _require_roles(caller, UserRole.ADMIN, UserRole.ROOT_ADMIN)
    target = _get_or_404(user_id)
    _guard_caller_scope(caller, target, "update")

    updates: dict = {"updatedAt": _now_iso()}
    if body.firstName is not None:
        updates["firstName"] = body.firstName
    if body.lastName is not None:
        updates["lastName"] = body.lastName

    updated = _repo_call_or_500(f"update user_id={user_id}", lambda: user_repo.update(user_id, updates))
    if not updated:
        raise HTTPException(status_code=404, detail="User not found")
    return UserResponse.from_user(updated)


def change_role(user_id: str, body: ChangeRoleRequest, caller: TokenClaims) -> UserResponse:
    _log.info("change_role user_id=%s new_role=%s caller=%s", user_id, body.role, caller.userId)
    _require_roles(caller, UserRole.ROOT_ADMIN)
    target = _get_or_404(user_id)

    # ── Cognito: move user between groups ─────────────────────────────────────
    cognito = _get_cognito()
    pool_id = _get_pool_id()
    cognito.admin_remove_user_from_group(
        UserPoolId=pool_id,
        Username=target.email,
        GroupName=target.role.value,
    )
    cognito.admin_add_user_to_group(
        UserPoolId=pool_id,
        Username=target.email,
        GroupName=body.role.value,
    )

    updates = {"role": body.role.value, "updatedAt": _now_iso()}
    updated = _repo_call_or_500(f"update user_id={user_id}", lambda: user_repo.update(user_id, updates))
    if not updated:
        raise HTTPException(status_code=404, detail="User not found")
    return UserResponse.from_user(updated)


def disable_user(user_id: str, caller: TokenClaims) -> UserResponse:
    _log.info("disable_user user_id=%s caller=%s", user_id, caller.userId)
    _require_roles(caller, UserRole.ADMIN, UserRole.ROOT_ADMIN)
    target = _get_or_404(user_id)
    _guard_caller_scope(caller, target, "disable")

    # ── Cognito: invalidate sessions + block new logins ───────────────────────
    cognito = _get_cognito()
    cognito.admin_disable_user(UserPoolId=_get_pool_id(), Username=target.email)

    updates = {"status": UserStatus.DISABLED.value, "updatedAt": _now_iso()}
    updated = _repo_call_or_500(f"update user_id={user_id}", lambda: user_repo.update(user_id, updates))
    if not updated:
        raise HTTPException(status_code=404, detail="User not found")

    # Publish reassignment event so client service redistributes this agent's clients
    if target.role == UserRole.AGENT:
        _publish_reassignment_event(user_id, caller.userId)

    return UserResponse.from_user(updated)


def enable_user(user_id: str, caller: TokenClaims) -> UserResponse:
    _log.info("enable_user user_id=%s caller=%s", user_id, caller.userId)
    _require_roles(caller, UserRole.ADMIN, UserRole.ROOT_ADMIN)
    target = _get_or_404(user_id)
    _guard_caller_scope(caller, target, "enable")

    # ── Cognito: re-allow logins ──────────────────────────────────────────────
    cognito = _get_cognito()
    cognito.admin_enable_user(UserPoolId=_get_pool_id(), Username=target.email)

    updates = {"status": UserStatus.ACTIVE.value, "updatedAt": _now_iso()}
    updated = _repo_call_or_500(f"update user_id={user_id}", lambda: user_repo.update(user_id, updates))
    if not updated:
        raise HTTPException(status_code=404, detail="User not found")
    return UserResponse.from_user(updated)


def delete_user(user_id: str, caller: TokenClaims) -> None:
    _log.info("delete_user user_id=%s caller=%s", user_id, caller.userId)
    _require_roles(caller, UserRole.ADMIN, UserRole.ROOT_ADMIN)
    target = _get_or_404(user_id)
    _guard_caller_scope(caller, target, "delete")

    # ── Cognito: permanently remove identity ──────────────────────────────────
    cognito = _get_cognito()
    cognito.admin_delete_user(UserPoolId=_get_pool_id(), Username=target.email)

    deleted = user_repo.delete(user_id)
    if not deleted:
        raise HTTPException(status_code=404, detail="User not found")


def reset_password(user_id: str, caller: TokenClaims) -> None:
    _log.info("reset_password user_id=%s caller=%s", user_id, caller.userId)
    _require_roles(caller, UserRole.ADMIN, UserRole.ROOT_ADMIN)
    target = _get_or_404(user_id)
    _guard_caller_scope(caller, target, "reset the password of")

    cognito = _get_cognito()
    pool_id = _get_pool_id()
    try:
        if os.environ.get("COGNITO_ENDPOINT"):
            # Local dev (moto): admin_reset_user_password requires CONFIRMED status which
            # moto-created users don't have. Use admin_set_user_password instead so the
            # call succeeds. No email is sent in local dev anyway.
            cognito.admin_set_user_password(
                UserPoolId=pool_id,
                Username=target.email,
                Password=_generate_temp_password(),
                Permanent=False,
            )
        else:
            # Production (real Cognito): triggers a password reset email to the user.
            cognito.admin_reset_user_password(
                UserPoolId=pool_id,
                Username=target.email,
            )
    except ClientError as e:
        code = e.response["Error"]["Code"]
        raise HTTPException(status_code=500, detail=f"Cognito error: {code}")
