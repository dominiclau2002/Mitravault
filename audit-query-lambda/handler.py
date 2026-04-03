"""Audit log query Lambda.

ALB-facing Lambda that exposes read APIs for the audit log stored in DynamoDB.

Endpoints:
  GET /api/v1/logs/recent?limit=20
  GET /api/v1/clients/{clientId}/activity?limit=50
  DELETE /api/v1/logs/client/{clientId}

Auth:
  - Requires Authorization: Bearer <Cognito access token>
  - RBAC by Cognito groups: ROOT_ADMIN / ADMIN / AGENT
  - ROOT_ADMIN: global recent (AllIndex).
  - ADMIN: recent logs merged from AgentIndex for agents created by that admin (user-service).
  - AGENT: scope restricted to assigned clients (resolved via client-service).
"""

from __future__ import annotations

import json
import logging
import os
import time
from datetime import datetime
from typing import Any, Optional

import boto3
import requests
from jose import JWTError, jwt

logger = logging.getLogger()
logger.setLevel(logging.INFO)

_jwks_cache: Optional[dict[str, Any]] = None
_jwks_cache_fetched_at: float = 0.0
_JWKS_CACHE_TTL_SECONDS = 300


def _json(status_code: int, body: Any, headers: Optional[dict[str, str]] = None) -> dict[str, Any]:
    return {
        "statusCode": status_code,
        "isBase64Encoded": False,
        "headers": {
            "Content-Type": "application/json",
            **(headers or {}),
        },
        "body": json.dumps(body),
    }


def _get_env(name: str, default: Optional[str] = None) -> str:
    value = os.environ.get(name, default)
    if value is None or value == "":
        raise KeyError(f"Missing required env var: {name}")
    return value


def _get_jwks() -> dict[str, Any]:
    global _jwks_cache, _jwks_cache_fetched_at
    now = time.time()
    if _jwks_cache is not None and (now - _jwks_cache_fetched_at) < _JWKS_CACHE_TTL_SECONDS:
        return _jwks_cache

    jwks_uri = _get_env("COGNITO_JWKS_URI")
    resp = requests.get(jwks_uri, timeout=5)
    resp.raise_for_status()
    _jwks_cache = resp.json()
    _jwks_cache_fetched_at = now
    return _jwks_cache


def _find_public_key(kid: str) -> dict[str, Any]:
    jwks = _get_jwks()
    for key in jwks.get("keys", []):
        if key.get("kid") == kid:
            return key
    raise PermissionError("Public key not found for token kid")


def _get_bearer_token(event: dict[str, Any]) -> str:
    headers = event.get("headers") or {}
    auth = headers.get("authorization") or headers.get("Authorization") or ""
    if not auth.startswith("Bearer "):
        raise PermissionError("Missing or malformed Authorization header")
    return auth[len("Bearer ") :].strip()


def _decode_and_verify_access_token(token: str) -> dict[str, Any]:
    issuer = _get_env("COGNITO_ISSUER_URI")
    expected_client_id = os.environ.get("COGNITO_AUDIENCE", "")

    unverified_header = jwt.get_unverified_header(token)
    kid = unverified_header.get("kid")
    if not kid:
        raise PermissionError("Token missing kid header")

    public_key = _find_public_key(kid)
    claims = jwt.decode(
        token,
        public_key,
        algorithms=["RS256"],
        issuer=issuer,
        options={"verify_exp": True, "verify_aud": False},
    )

    if claims.get("token_use") != "access":
        raise PermissionError("Invalid token_use (expected access token)")

    if expected_client_id:
        token_client_id = claims.get("client_id", "")
        if token_client_id != expected_client_id:
            raise PermissionError("Token client_id does not match expected audience")

    sub = claims.get("sub", "")
    if not sub:
        raise PermissionError("Token missing sub claim")

    return claims


def _role_from_claims(claims: dict[str, Any]) -> str:
    groups = claims.get("cognito:groups") or []
    if not isinstance(groups, list):
        groups = [groups]
    normalized = {str(g).upper() for g in groups}
    if "ROOT_ADMIN" in normalized:
        return "ROOT_ADMIN"
    if "ADMIN" in normalized:
        return "ADMIN"
    return "AGENT"


def _parse_limit(query: dict[str, Any] | None, default: int, max_limit: int) -> int:
    if not query:
        return default
    raw = query.get("limit")
    try:
        value = int(raw)
        if value <= 0:
            return default
        return min(value, max_limit)
    except Exception:
        return default


def _ddb() -> Any:
    table_name = _get_env("DYNAMODB_TABLE_LOGS")
    endpoint_url = os.environ.get("DYNAMODB_ENDPOINT_URL") or os.environ.get("DYNAMODB_ENDPOINT")
    if endpoint_url:
        return boto3.resource("dynamodb", endpoint_url=endpoint_url).Table(table_name)
    return boto3.resource("dynamodb").Table(table_name)


def _client_service_url() -> str:
    return _get_env("CLIENT_SERVICE_URL")


def _user_service_base_url() -> str:
    """Base URL for user-service (scheme + host, no path), e.g. https://crm.example.com"""
    raw = os.environ.get("USER_SERVICE_URL", "").strip()
    if not raw:
        raise KeyError("USER_SERVICE_URL")
    return raw.rstrip("/")


def _fetch_managed_agent_ids(bearer_token: str) -> list[str]:
    """ADMIN-only: Cognito subs of agents created by this admin (user-service)."""
    base = _user_service_base_url()
    url = f"{base}/api/v1/users/managed-agent-ids"
    resp = requests.get(
        url,
        headers={"Accept": "application/json", "Authorization": f"Bearer {bearer_token}"},
        timeout=5,
    )
    if resp.status_code == 401:
        raise PermissionError("Invalid authentication token")
    if resp.status_code == 403:
        raise PermissionError("Role not permitted")
    if resp.status_code != 200:
        logger.warning(
            "user-service managed-agent-ids failed status=%s body=%s",
            resp.status_code,
            resp.text[:200],
        )
        raise RuntimeError("Failed to resolve managed agents")

    payload = resp.json()
    if not isinstance(payload, dict):
        return []
    raw_ids = payload.get("agentIds")
    if not isinstance(raw_ids, list):
        return []
    return [str(x).strip() for x in raw_ids if str(x).strip()]


def _resolve_agent_client_ids(agent_id: str, bearer_token: str) -> list[str]:
    # Mirrors transaction-service AgentClientLookupService strategy: call client-service GET /api/v1/clients
    # and parse clientId list from response; client-service already enforces AGENT ownership.
    base = _client_service_url().rstrip("/")
    # Allow CLIENT_SERVICE_URL to be either:
    #  - base URL (e.g. https://crm.example.com)
    #  - full clients endpoint (e.g. https://crm.example.com/api/v1/clients)
    url = base if base.endswith("/api/v1/clients") else f"{base}/api/v1/clients"
    resp = requests.get(
        url,
        headers={"Accept": "application/json", "Authorization": f"Bearer {bearer_token}"},
        timeout=5,
    )

    if resp.status_code == 401:
        raise PermissionError("Invalid authentication token")
    if resp.status_code == 403:
        raise PermissionError("Role not permitted")
    if resp.status_code != 200:
        logger.warning("client-service lookup failed status=%s body=%s", resp.status_code, resp.text[:200])
        raise RuntimeError("Failed to resolve agent clients")

    payload = resp.json()
    if not isinstance(payload, list):
        return []

    client_ids: list[str] = []
    seen: set[str] = set()
    for item in payload:
        if not isinstance(item, dict):
            continue
        cid = str(item.get("clientId", "")).strip()
        if cid and cid not in seen:
            seen.add(cid)
            client_ids.append(cid)
    return client_ids


def _map_log_item_to_ui_row(item: dict[str, Any], *, entity_type: str = "CLIENT") -> dict[str, Any]:
    # DynamoDB schema: log_id, datetime, client_id, crud_type, agent_id, changes (JSON string)
    dt = item.get("datetime") or ""
    client_id = item.get("client_id") or ""
    agent_id = item.get("agent_id") or "-"
    crud_type = item.get("crud_type") or "UNKNOWN"
    changes_raw = item.get("changes") or "[]"
    try:
        changes = json.loads(changes_raw) if isinstance(changes_raw, str) else changes_raw
    except Exception:
        changes = []

    # Summary: keep minimal but readable; frontend search includes summary/entity/operation/agentId/details.action.
    summary = f"{crud_type} client {client_id}"
    if crud_type == "UPDATE" and isinstance(changes, list) and changes:
        # mimic screenshot style: e.g. "lastName" when single field
        first_field = changes[0].get("field") if isinstance(changes[0], dict) else None
        if first_field:
            summary = str(first_field)
        else:
            summary = f"{len(changes)} attributes changed"

    effective_entity_type = item.get("entity_type") or entity_type or "CLIENT"

    return {
        "id": item.get("log_id") or f"{client_id}-{dt}",
        "timestamp": dt,
        "operation": crud_type,
        "entityType": effective_entity_type,
        "summary": summary,
        "agentId": agent_id,
        "details": {
            "action": crud_type,
            "clientId": client_id,
            "accountId": None,
            "actorId": agent_id if agent_id != "-" else None,
        },
    }


def _query_client_activity(table: Any, client_id: str, limit: int) -> list[dict[str, Any]]:
    from boto3.dynamodb.conditions import Key

    resp = table.query(
        IndexName="ClientIndex",
        KeyConditionExpression=Key("client_id").eq(str(client_id)),
        ScanIndexForward=False,
        Limit=limit,
    )
    items = resp.get("Items") or []
    return [_map_log_item_to_ui_row(it, entity_type="CLIENT") for it in items]


def _query_agent_activity(table: Any, agent_id: str, limit: int) -> list[dict[str, Any]]:
    from boto3.dynamodb.conditions import Key

    resp = table.query(
        IndexName="AgentIndex",
        KeyConditionExpression=Key("agent_id").eq(str(agent_id)),
        ScanIndexForward=False,
        Limit=limit,
    )
    items = resp.get("Items") or []
    return [_map_log_item_to_ui_row(it) for it in items]


def _query_admin_recent(table: Any, limit: int) -> list[dict[str, Any]]:
    from boto3.dynamodb.conditions import Key

    resp = table.query(
        IndexName="AllIndex",
        KeyConditionExpression=Key("scope_pk").eq("ALL"),
        ScanIndexForward=False,
        Limit=limit,
    )
    items = resp.get("Items") or []
    return [_map_log_item_to_ui_row(it) for it in items]


def _truthy_env(name: str, default: str = "false") -> bool:
    raw = os.environ.get(name, default)
    return str(raw).strip().lower() in {"1", "true", "yes", "y", "on"}


def _query_admin_recent_scan_fallback(table: Any, limit: int) -> list[dict[str, Any]]:
    """
    DEV/LOCAL fallback when AllIndex is empty (e.g. historic rows missing scope_pk=ALL).

    This uses a DynamoDB Scan (expensive) and sorts in-memory by datetime desc.
    Do NOT rely on this at scale; production path should be AllIndex.
    """
    scan_limit = min(max(limit * 10, 200), 2000)
    resp = table.scan(Limit=scan_limit)
    items = resp.get("Items") or []
    rows = [_map_log_item_to_ui_row(it) for it in items]

    def sort_key(row: dict[str, Any]) -> float:
        ts = row.get("timestamp") or ""
        try:
            return datetime.fromisoformat(ts.replace("Z", "+00:00")).timestamp()
        except Exception:
            return 0.0

    rows.sort(key=sort_key, reverse=True)
    return rows[:limit]


def _row_timestamp_sort_key(row: dict[str, Any]) -> float:
    ts = row.get("timestamp") or ""
    try:
        return datetime.fromisoformat(ts.replace("Z", "+00:00")).timestamp()
    except Exception:
        return 0.0


def _merge_recent_row_buckets(buckets: list[list[dict[str, Any]]], limit: int) -> list[dict[str, Any]]:
    idx = [0] * len(buckets)
    merged: list[dict[str, Any]] = []
    while len(merged) < limit:
        best_i = -1
        best_t = -1.0
        for i, bucket in enumerate(buckets):
            j = idx[i]
            if j >= len(bucket):
                continue
            t = _row_timestamp_sort_key(bucket[j])
            if t > best_t:
                best_t = t
                best_i = i
        if best_i == -1:
            break
        merged.append(buckets[best_i][idx[best_i]])
        idx[best_i] += 1
    return merged


def _query_visible_clients_recent(table: Any, client_ids: list[str], limit: int) -> list[dict[str, Any]]:
    if not client_ids:
        return []

    per_client_fetch = min(max(limit, 20), 50)
    buckets: list[list[dict[str, Any]]] = [
        _query_client_activity(table, cid, per_client_fetch) for cid in client_ids
    ]
    return _merge_recent_row_buckets(buckets, limit)


def _query_managed_agents_recent(table: Any, agent_ids: list[str], limit: int) -> list[dict[str, Any]]:
    if not agent_ids:
        return []
    per_agent_fetch = min(max(limit, 20), 50)
    buckets: list[list[dict[str, Any]]] = [
        _query_agent_activity(table, aid, per_agent_fetch) for aid in agent_ids
    ]
    return _merge_recent_row_buckets(buckets, limit)


def _handle_recent(event: dict[str, Any]) -> dict[str, Any]:
    token = _get_bearer_token(event)
    claims = _decode_and_verify_access_token(token)
    role = _role_from_claims(claims)
    agent_id = claims.get("sub", "")

    limit = _parse_limit(event.get("queryStringParameters"), default=20, max_limit=100)
    table = _ddb()

    if role == "ROOT_ADMIN":
        # Platform-level view: global recent.
        items = _query_admin_recent(table, limit=limit)
        if not items and _truthy_env("ALLOW_ADMIN_SCAN_FALLBACK", default="true"):
            items = _query_admin_recent_scan_fallback(table, limit=limit)
    elif role == "ADMIN":
        # Scoped to agents this admin created (user-service); merge AgentIndex per agent.
        try:
            agent_ids = _fetch_managed_agent_ids(token)
        except KeyError:
            logger.error("USER_SERVICE_URL is not set — cannot scope ADMIN recent logs")
            return _json(503, {"message": "USER_SERVICE_URL not configured"})
        except RuntimeError as exc:
            logger.warning("managed-agent-ids resolution failed: %s", exc)
            return _json(502, {"message": str(exc) or "Upstream user-service error"})
        items = _query_managed_agents_recent(table, agent_ids=agent_ids, limit=limit)
    else:
        client_ids = _resolve_agent_client_ids(agent_id, token)
        items = _query_visible_clients_recent(table, client_ids=client_ids, limit=limit)

    return _json(200, {"items": items, "total": len(items)})


def _handle_client_activity(event: dict[str, Any]) -> dict[str, Any]:
    token = _get_bearer_token(event)
    claims = _decode_and_verify_access_token(token)
    role = _role_from_claims(claims)
    agent_id = claims.get("sub", "")

    limit = _parse_limit(event.get("queryStringParameters"), default=50, max_limit=200)

    # ALB event provides pathParameters only if configured; for wildcard we parse from path.
    path = (event.get("path") or "").strip()
    # /api/v1/clients/{clientId}/activity
    parts = [p for p in path.split("/") if p]
    try:
        client_id = parts[3]  # ["api","v1","clients","{id}","activity"]
    except Exception:
        return _json(400, {"message": "Invalid client activity path"})

    if role == "AGENT":
        # Ensure agent owns the client by verifying it is in their visible client list.
        visible = set(_resolve_agent_client_ids(agent_id, token))
        if str(client_id) not in visible:
            return _json(403, {"message": "Forbidden"})

    table = _ddb()
    items = _query_client_activity(table, client_id=str(client_id), limit=limit)
    return _json(200, {"items": items, "total": len(items)})


def _handle_delete_client_logs(event: dict[str, Any]) -> dict[str, Any]:
    from boto3.dynamodb.conditions import Key

    token = _get_bearer_token(event)
    claims = _decode_and_verify_access_token(token)
    role = _role_from_claims(claims)
    agent_id = claims.get("sub", "")

    path = (event.get("path") or "").strip()
    parts = [p for p in path.split("/") if p]
    try:
        client_id = parts[4]  # ["api","v1","logs","client","{id}"]
    except Exception:
        return _json(400, {"message": "Invalid client log-delete path"})

    if role != "AGENT":
        return _json(403, {"message": "Role not permitted"})

    visible = set(_resolve_agent_client_ids(agent_id, token))
    if str(client_id) not in visible:
        return _json(403, {"message": "Forbidden"})

    table = _ddb()
    deleted = 0
    last_evaluated_key: Optional[dict[str, Any]] = None
    while True:
        query_kwargs: dict[str, Any] = {
            "IndexName": "ClientIndex",
            "KeyConditionExpression": Key("client_id").eq(str(client_id)),
            "ProjectionExpression": "log_id, #dt",
            "ExpressionAttributeNames": {"#dt": "datetime"},
        }
        if last_evaluated_key:
            query_kwargs["ExclusiveStartKey"] = last_evaluated_key
        response = table.query(**query_kwargs)
        items = response.get("Items") or []
        for item in items:
            table.delete_item(Key={"log_id": item["log_id"], "datetime": item["datetime"]})
            deleted += 1
        last_evaluated_key = response.get("LastEvaluatedKey")
        if not last_evaluated_key:
            break

    erasure_request_id = (
        (event.get("headers") or {}).get("X-Erasure-Request-Id")
        or (event.get("headers") or {}).get("x-erasure-request-id")
    )
    return _json(
        200,
        {
            "clientId": str(client_id),
            "deleted": deleted,
            "erasureRequestId": erasure_request_id,
        },
    )


def handler(event: dict[str, Any], context: Any) -> dict[str, Any]:
    try:
        path = (event.get("path") or "").strip()
        method = (event.get("httpMethod") or "GET").upper()

        if method == "GET":
            if path in ("/api/v1/logs/recent", "/api/v1/logs/recent/"):
                return _handle_recent(event)
            if path.endswith("/activity") and path.startswith("/api/v1/clients/"):
                return _handle_client_activity(event)
            return _json(404, {"message": "Not found"})

        if method == "DELETE":
            if path.startswith("/api/v1/logs/client/"):
                return _handle_delete_client_logs(event)
            return _json(404, {"message": "Not found"})

        return _json(405, {"message": "Method not allowed"})

    except PermissionError as exc:
        return _json(401, {"message": str(exc) or "Unauthorized"})
    except JWTError as exc:
        return _json(401, {"message": f"Invalid token: {exc}"})
    except requests.RequestException as exc:
        logger.exception("Upstream request failed")
        return _json(502, {"message": "Upstream request failed"})
    except Exception:
        logger.exception("Unhandled error")
        return _json(500, {"message": "Internal server error"})

