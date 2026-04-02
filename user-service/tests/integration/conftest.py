"""
Integration test fixtures.

Prerequisites — the full Docker stack must be running:
  docker-compose up

Run tests inside the Docker network (service names resolve):
  docker-compose run --rm app pytest tests/integration/ -v

Or from the host (override URLs via env vars):
  API_BASE=http://localhost:8000 COGNITO_SIM=http://localhost:9999 pytest tests/integration/ -v

The stack (internal service names / host-mapped ports):
  http://app:8000              (localhost:8000)  — user-service (uvicorn)
  http://dynamodb-local:8000   (localhost:8001)  — DynamoDB local
  http://moto-server:5000      (localhost:5001)  — moto-server (Cognito admin ops)
  http://cognito-simulator:9999 (localhost:9999) — JWT issuance + JWKS

start.sh seeds ROOT_ADMIN (fixed userId below) into DynamoDB and moto-server
Cognito before uvicorn starts, so it is always present when tests run.
"""
import os
import pytest
import requests as req_lib

# ── Constants ─────────────────────────────────────────────────────────────────
# Default to Docker service names so `docker-compose run --rm app pytest` works
# out of the box.  Override via env vars when running tests from the host.
API_BASE = os.environ.get("API_BASE", "http://app:8000/api/v1")
COGNITO_SIM = os.environ.get("COGNITO_SIM", "http://cognito-simulator:9999")

# Fixed UUID seeded by scripts/seed_root_admin.py — must match ROOT_ADMIN_ID there
ROOT_ADMIN_ID = "00000000-0000-0000-0000-000000000001"

# The issuer the app validates against (COGNITO_ISSUER_URI in docker-compose).
# The cognito-simulator is configured with ISSUER=http://localhost:9999 so tokens
# carry this iss claim, which matches what the app expects.
_ISSUER = "http://localhost:9999"


# ── Token helpers ─────────────────────────────────────────────────────────────

def get_token(user_id: str, groups: str) -> str:
    """
    Fetches a signed JWT from the cognito-simulator for the given user/groups.
    The issuer is forced to match COGNITO_ISSUER_URI so the app accepts the token.
    """
    resp = req_lib.get(
        f"{COGNITO_SIM}/token",
        params={
            "user": user_id,
            "groups": groups,
            "aud": "user-service",
            "issuer": _ISSUER,
        },
        timeout=5,
    )
    resp.raise_for_status()
    return resp.json()["access_token"]


def auth(token: str) -> dict:
    """Returns an Authorization header dict for requests."""
    return {"Authorization": f"Bearer {token}"}


# ── Session-scoped fixtures (computed once per test session) ──────────────────

@pytest.fixture(scope="session")
def root_token() -> str:
    return get_token(ROOT_ADMIN_ID, "ROOT_ADMIN")


@pytest.fixture(scope="session")
def root_headers(root_token: str) -> dict:
    return auth(root_token)


@pytest.fixture(scope="session")
def admin_user(root_headers: dict):
    """Creates a shared ADMIN user for the session. ROOT_ADMIN creates ADMINs."""
    body = {
        "email": "session.admin@scrooge.bank",
        "firstName": "Session",
        "lastName": "Admin",
        "role": "ADMIN",
    }
    resp = req_lib.post(f"{API_BASE}/users", json=body, headers=root_headers, timeout=10)
    assert resp.status_code == 201, f"Admin setup failed: {resp.text}"
    user = resp.json()
    yield user
    req_lib.delete(f"{API_BASE}/users/{user['userId']}", headers=root_headers, timeout=10)


@pytest.fixture(scope="session")
def admin_token(admin_user: dict) -> str:
    return get_token(admin_user["userId"], "ADMIN")


@pytest.fixture(scope="session")
def admin_headers(admin_token: str) -> dict:
    return auth(admin_token)


# ── Function-scoped fixtures (per test) ───────────────────────────────────────

@pytest.fixture
def agent_user(admin_headers: dict, root_headers: dict):
    """
    Creates a fresh AGENT via an ADMIN before the test and deletes it after.
    Yields the full JSON response body (includes userId).
    """
    body = {
        "email": "test.agent@scrooge.bank",
        "firstName": "Test",
        "lastName": "Agent",
        "role": "AGENT",
    }
    resp = req_lib.post(f"{API_BASE}/users", json=body, headers=admin_headers, timeout=10)
    assert resp.status_code == 201, f"Setup failed: {resp.text}"
    user = resp.json()

    yield user

    # Teardown — tolerate 404 if the test itself deleted the user
    req_lib.delete(
        f"{API_BASE}/users/{user['userId']}", headers=root_headers, timeout=10
    )
