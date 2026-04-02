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


def handler(event: dict[str, Any], context: Any) -> dict[str, Any]:
    """SQS event handler — processes up to 10 audit log records per invocation."""
    # Read env var inside handler so tests can set it via monkeypatch/fixture
    # before the function runs, without failing at import/collection time.
    table_name = os.environ["DYNAMODB_TABLE_LOGS"]
    table = boto3.resource("dynamodb").Table(table_name)
    records = event.get("Records", [])

    for record in records:
        try:
            body = json.loads(record["body"])
            _write_log(table, body)
        except Exception as exc:
            # Best-effort queue has no DLQ — log the error and skip rather than
            # failing the whole batch. A single malformed message should not
            # block the remaining audit entries.
            logger.error(
                "Failed to process record messageId=%s error=%s body=%s",
                record.get("messageId", "?"),
                exc,
                record.get("body", "")[:200],
            )

    return {}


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

    item: dict[str, Any] = {
        "log_id": log_id,
        "datetime": event_timestamp,
        "client_id": client_id,
        "crud_type": body.get("crudType", "UNKNOWN"),
        "agent_id": body.get("agentId", "unknown"),
        "admin_id": body.get("adminId", None),
        "scope_pk": "ALL",
        "changes": json.dumps(body.get("changes", [])),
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
