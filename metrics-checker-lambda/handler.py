"""Lambda checker for authenticated service metrics endpoints.

Responsibility:
- Obtain Cognito access token via client_credentials.
- Call one or more metrics endpoints with bearer auth.
- Return endpoint health summary and fail invocation on endpoint errors.
"""

from __future__ import annotations

import base64
import json
import os
import time
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass
from typing import Any


_TOKEN_CACHE: dict[str, Any] = {"access_token": None, "expires_at": 0}


@dataclass(frozen=True)
class CheckerConfig:
    token_url: str
    client_id: str
    client_secret: str
    scope: str
    endpoints: list[str]
    timeout_seconds: float


def lambda_handler(event: dict[str, Any] | None, context: Any) -> dict[str, Any]:
    """Checks configured metrics endpoints and raises on auth/request failures."""
    config = _load_config(event or {})
    token = _get_access_token(config)
    checks = [_check_endpoint(url, token, config.timeout_seconds) for url in config.endpoints]

    failures = [result for result in checks if not result["ok"]]
    response = {
        "checkedAtEpochMs": int(time.time() * 1000),
        "checkedCount": len(checks),
        "failedCount": len(failures),
        "checks": checks,
    }
    if failures:
        raise RuntimeError(json.dumps(response, separators=(",", ":")))
    return response


def _load_config(event: dict[str, Any]) -> CheckerConfig:
    endpoints = event.get("endpoints") or os.getenv("METRICS_ENDPOINTS", "")
    endpoint_list = [entry.strip() for entry in str(endpoints).split(",") if entry.strip()]
    if not endpoint_list:
        raise ValueError("METRICS_ENDPOINTS must include at least one URL")

    token_url = os.getenv("COGNITO_TOKEN_URL", "").strip()
    client_id = os.getenv("COGNITO_CLIENT_ID", "").strip()
    client_secret = os.getenv("COGNITO_CLIENT_SECRET", "").strip()
    scope = os.getenv("COGNITO_SCOPE", "").strip()
    timeout_seconds = float(os.getenv("HTTP_TIMEOUT_SECONDS", "6"))

    if not token_url:
        raise ValueError("COGNITO_TOKEN_URL is required")
    if not client_id:
        raise ValueError("COGNITO_CLIENT_ID is required")
    if not client_secret:
        raise ValueError("COGNITO_CLIENT_SECRET is required")

    return CheckerConfig(
        token_url=token_url,
        client_id=client_id,
        client_secret=client_secret,
        scope=scope,
        endpoints=endpoint_list,
        timeout_seconds=timeout_seconds,
    )


def _get_access_token(config: CheckerConfig) -> str:
    now = int(time.time())
    cached = _TOKEN_CACHE.get("access_token")
    expires_at = int(_TOKEN_CACHE.get("expires_at", 0))
    if cached and now < expires_at:
        return str(cached)

    form = {"grant_type": "client_credentials"}
    if config.scope:
        form["scope"] = config.scope
    body = urllib.parse.urlencode(form).encode("utf-8")

    credentials = f"{config.client_id}:{config.client_secret}".encode("utf-8")
    auth_value = "Basic " + base64.b64encode(credentials).decode("ascii")

    request = urllib.request.Request(
        config.token_url,
        data=body,
        method="POST",
        headers={
            "Authorization": auth_value,
            "Content-Type": "application/x-www-form-urlencoded",
            "Accept": "application/json",
        },
    )
    with urllib.request.urlopen(request, timeout=config.timeout_seconds) as response:
        payload = json.loads(response.read().decode("utf-8"))

    token = str(payload.get("access_token", "")).strip()
    expires_in = int(payload.get("expires_in", 300))
    if not token:
        raise RuntimeError("Cognito token response missing access_token")

    # Refresh early by 30 seconds to avoid near-expiry race.
    _TOKEN_CACHE["access_token"] = token
    _TOKEN_CACHE["expires_at"] = int(time.time()) + max(1, expires_in - 30)
    return token


def _check_endpoint(url: str, token: str, timeout_seconds: float) -> dict[str, Any]:
    request = urllib.request.Request(
        url,
        method="GET",
        headers={
            "Authorization": f"Bearer {token}",
            "Accept": "application/json",
        },
    )

    try:
        with urllib.request.urlopen(request, timeout=timeout_seconds) as response:
            raw = response.read().decode("utf-8")
            data = json.loads(raw) if raw else {}
            return {
                "url": url,
                "ok": 200 <= response.status < 300,
                "status": response.status,
                "reassignmentDeadLetterCount": data.get("reassignmentDeadLetterCount"),
                "gdprDeadLetterCount": data.get("gdprDeadLetterCount"),
                "totalDeadLetterCount": data.get("totalDeadLetterCount"),
                "oldestReassignmentDeadLetterAgeMinutes": data.get("oldestReassignmentDeadLetterAgeMinutes"),
                "reassignmentFailedDueCount": data.get("reassignmentFailedDueCount"),
                "observedAt": data.get("observedAt"),
            }
    except urllib.error.HTTPError as error:
        return {"url": url, "ok": False, "status": error.code, "error": "http_error"}
    except (urllib.error.URLError, TimeoutError) as error:
        return {"url": url, "ok": False, "status": None, "error": str(error)}
