"""Centralised audit logging Lambda.

Triggered by the SQS Logging queue. Consumes LogMessage events published by
the client-service (via transactional outbox) and account-service (direct publish),
then writes audit records to the DynamoDB Logs table.

Schema written to DynamoDB:
  log_id      (S, PK)  — message UUID
  datetime    (S, SK)  — ISO 8601 event timestamp
  client_id   (S, GSI) — client the action was performed on
  crud_type   (S)      — CREATE | READ | UPDATE | DELETE
  agent_id    (S)      — Cognito subject of the acting user (agent/admin)
  admin_id    (S, GSI) — supervisor/tenant admin id for the acting user
  changes     (S)      — JSON array of {field, before, after} (empty for non-UPDATE)
  expires_at  (N)      — Unix epoch for DynamoDB TTL (GDPR Article 5: 1-year retention)
"""

from __future__ import annotations

import json
import logging
import os
import uuid
from datetime import datetime, timedelta, timezone
from typing import Any

import boto3
from botocore.exceptions import ClientError

logger = logging.getLogger()
logger.setLevel(logging.INFO)

_TTL_DAYS = 365  # GDPR Article 5: audit logs retained for 1 year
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

def _dynamodb_resource() -> Any:
    """Build DynamoDB resource from env (supports local endpoint for docker-compose)."""
    region = os.environ.get("AWS_REGION") or os.environ.get("AWS_DEFAULT_REGION") or "ap-southeast-1"
    endpoint = os.environ.get("DYNAMODB_ENDPOINT_URL", "").strip() or None
    kwargs: dict[str, Any] = {"region_name": region}
    if endpoint:
        kwargs["endpoint_url"] = endpoint
        kwargs["aws_access_key_id"] = os.environ.get("AWS_ACCESS_KEY_ID", "test")
        kwargs["aws_secret_access_key"] = os.environ.get("AWS_SECRET_ACCESS_KEY", "test")
    return boto3.resource("dynamodb", **kwargs)


def handler(event: dict[str, Any], context: Any) -> dict[str, Any]:
    """SQS event handler — processes up to 10 audit log records per invocation."""
    # Read env var inside handler so tests can set it via monkeypatch/fixture
    # before the function runs, without failing at import/collection time.
    table_name = os.environ["DYNAMODB_TABLE_LOGS"]
    table = _dynamodb_resource().Table(table_name)
    records = event.get("Records", [])
    failed = 0

    for record in records:
        try:
            body = json.loads(record["body"])
            _write_log(table, body)
        except Exception as exc:
            # Best-effort queue has no DLQ — log the error and skip rather than
            # failing the whole batch. A single malformed message should not
            # block the remaining audit entries.
            logger.error(
                "Failed to process audit record messageId=%s errorType=%s error=%s",
                record.get("messageId", "?"),
                type(exc).__name__,
                exc,
            )
            failed += 1

    return {"processed": len(records) - failed, "failed": failed}


def _write_log(table: Any, body: dict[str, Any]) -> None:
    log_id = body.get("id") or str(uuid.uuid4())
    event_timestamp = body.get("eventTimestamp") or datetime.now(timezone.utc).isoformat()

    # clientId is Long (number) from client-service, String (UUID) from account-service.
    # Normalise to String — DynamoDB client_id attribute is type S.
    client_id = str(body.get("clientId", "unknown"))

    expires_at = int(
        (datetime.now(timezone.utc) + timedelta(days=_TTL_DAYS)).timestamp()
    )

    # Allow both camelCase and snake_case for extended fields so
    # new publishers (e.g. user-service) can send either style.
    entity_type = body.get("entityType") or body.get("entity_type") or "CLIENT"
    user_id = body.get("userId") or body.get("user_id")

    sanitized_changes = _sanitize_changes(body.get("changes"))

    item: dict[str, Any] = {
        "log_id": log_id,
        "datetime": event_timestamp,
        "client_id": client_id,
        "crud_type": body.get("crudType", "UNKNOWN"),
        "agent_id": body.get("agentId", "unknown"),
        "admin_id": body.get("adminId", None),
        "scope_pk": "ALL",
        "changes": json.dumps(sanitized_changes),
        "expires_at": expires_at,
        "entity_type": entity_type,
    }

    if user_id:
        item["user_id"] = str(user_id)

    try:
        table.put_item(Item=item)
        logger.info(
            "Wrote audit log log_id=%s crud_type=%s client_id=%s agent_id=%s",
            log_id,
            item["crud_type"],
            client_id,
            item["agent_id"],
        )
    except ClientError as exc:
        logger.error(
            "DynamoDB put_item failed log_id=%s error=%s",
            log_id,
            exc.response["Error"]["Message"],
        )
        raise


def _sanitize_changes(raw_changes: Any) -> list[dict[str, Any]]:
    if not isinstance(raw_changes, list):
        return []
    sanitized: list[dict[str, Any]] = []
    for change in raw_changes:
        if not isinstance(change, dict):
            continue
        field = str(change.get("field", "UNKNOWN")).strip()
        normalized_field = _normalize_field(field)
        sanitized.append(
            {
                "field": normalized_field,
                "before": _mask_for_field(normalized_field, change.get("before")),
                "after": _mask_for_field(normalized_field, change.get("after")),
            }
        )
    return sanitized


def _normalize_field(field: str) -> str:
    if field is None:
        return "UNKNOWN"
    key = str(field).strip()
    if not key:
        return "UNKNOWN"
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
    return lookup.get(compact, "UNKNOWN")


def _mask_for_field(field: str, value: Any) -> Any:
    if value is None:
        return None
    text = str(value)
    if text.strip() == "":
        return text

    normalized = field.upper()
    if normalized == "EMAIL":
        return _mask_email(text)
    if normalized in {"PHONE", "PHONE_NUMBER"}:
        return _mask_phone(text)
    if normalized in {"ADDRESS"}:
        return _REDACTED
    if normalized in {"FIRST_NAME", "LAST_NAME", "NAME"}:
        return _mask_name(text)
    if normalized in {"DATE_OF_BIRTH", "DOB"}:
        return _mask_dob(text)
    if normalized == "POSTAL_CODE":
        return _mask_postal_code(text)
    if normalized in _PASSTHROUGH_FIELDS:
        return text
    return _REDACTED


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
