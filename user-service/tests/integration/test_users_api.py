"""
Integration tests — real HTTP requests against the running Docker stack.

Run with:
  docker-compose up -d                                        # start the full stack first
  docker-compose run --rm app pytest tests/integration/ -v   # tests run inside Docker network
"""
import pytest
import requests
import json

from tests.integration.conftest import API_BASE, ROOT_ADMIN_ID, get_token, auth


# ── Auth / Security ───────────────────────────────────────────────────────────

def test_no_token_returns_401() -> None:
    resp = requests.get(f"{API_BASE}/users", timeout=5)
    assert resp.status_code == 401


def test_invalid_token_returns_401() -> None:
    resp = requests.get(
        f"{API_BASE}/users",
        headers={"Authorization": "Bearer not.a.real.token"},
        timeout=5,
    )
    assert resp.status_code == 401


def test_agent_cannot_list_users(root_headers: dict, agent_user: dict) -> None:
    agent_token = get_token(agent_user["userId"], "AGENT")
    resp = requests.get(f"{API_BASE}/users", headers=auth(agent_token), timeout=5)
    assert resp.status_code == 403


def test_agent_can_view_own_profile(root_headers: dict, agent_user: dict) -> None:
    agent_token = get_token(agent_user["userId"], "AGENT")
    resp = requests.get(
        f"{API_BASE}/users/{agent_user['userId']}",
        headers=auth(agent_token),
        timeout=5,
    )
    try:
        response_body = json.dumps(resp.json(), indent=2)
    except ValueError:
        response_body = resp.text

    print("status:", resp.status_code, flush=True)
    print("body:\n", response_body, flush=True)

    if resp.status_code != 200:
        pytest.fail(
            "Self-profile request failed\n"
            f"expected_status: 200\n"
            f"actual_status: {resp.status_code}\n"
            f"response_body:\n{response_body}"
        )

    assert resp.json()["userId"] == agent_user["userId"], (
        f"Expected userId={agent_user['userId']}. Response body: {response_body}"
    )


def test_agent_cannot_view_other_profile(root_headers: dict, agent_user: dict) -> None:
    # A different agent tries to view agent_user's profile
    other_token = get_token("other-agent-id", "AGENT")
    resp = requests.get(
        f"{API_BASE}/users/{agent_user['userId']}",
        headers=auth(other_token),
        timeout=5,
    )
    assert resp.status_code == 403


# ── POST /users ───────────────────────────────────────────────────────────────

def test_create_agent_returns_201(admin_headers: dict, root_headers: dict) -> None:
    body = {
        "email": "new.agent.create@scrooge.bank",
        "firstName": "New",
        "lastName": "Agent",
        "role": "AGENT",
    }
    resp = requests.post(f"{API_BASE}/users", json=body, headers=admin_headers, timeout=10)
    assert resp.status_code == 201
    data = resp.json()
    assert data["email"] == body["email"]
    assert data["role"] == "AGENT"
    assert data["status"] == "ACTIVE"
    assert "userId" in data

    # Cleanup
    requests.delete(f"{API_BASE}/users/{data['userId']}", headers=root_headers, timeout=10)


def test_root_admin_create_agent_returns_403(root_headers: dict) -> None:
    body = {
        "email": "forbidden.agent@scrooge.bank",
        "firstName": "Forbidden",
        "lastName": "Agent",
        "role": "AGENT",
    }
    resp = requests.post(f"{API_BASE}/users", json=body, headers=root_headers, timeout=10)
    assert resp.status_code == 403


def test_create_duplicate_email_returns_409(admin_headers: dict, agent_user: dict) -> None:
    body = {
        "email": agent_user["email"],  # same email as the fixture agent
        "firstName": "Dup",
        "lastName": "User",
        "role": "AGENT",
    }
    resp = requests.post(f"{API_BASE}/users", json=body, headers=admin_headers, timeout=10)
    assert resp.status_code == 409


def test_create_root_admin_via_api_returns_422(root_headers: dict) -> None:
    body = {
        "email": "root2@scrooge.bank",
        "firstName": "Root",
        "lastName": "Two",
        "role": "ROOT_ADMIN",
    }
    resp = requests.post(f"{API_BASE}/users", json=body, headers=root_headers, timeout=10)
    # ROOT_ADMIN is blocked by the CreateUserRequest validator
    assert resp.status_code == 422


# ── GET /users ────────────────────────────────────────────────────────────────

def test_list_users_returns_at_least_root_admin(root_headers: dict) -> None:
    resp = requests.get(f"{API_BASE}/users", headers=root_headers, timeout=5)
    assert resp.status_code == 200
    data = resp.json()
    assert isinstance(data, list)
    assert len(data) >= 1
    ids = [u["userId"] for u in data]
    assert ROOT_ADMIN_ID in ids


# ── GET /users/{userId} ───────────────────────────────────────────────────────

def test_get_existing_user(root_headers: dict, agent_user: dict) -> None:
    resp = requests.get(
        f"{API_BASE}/users/{agent_user['userId']}", headers=root_headers, timeout=5
    )
    assert resp.status_code == 200
    assert resp.json()["userId"] == agent_user["userId"]


def test_get_nonexistent_user_returns_404(root_headers: dict) -> None:
    resp = requests.get(f"{API_BASE}/users/does-not-exist", headers=root_headers, timeout=5)
    assert resp.status_code == 404


def test_admin_cannot_view_root_admin_profile(root_headers: dict) -> None:
    # Create an ADMIN first
    body = {
        "email": "temp.admin@scrooge.bank",
        "firstName": "Temp",
        "lastName": "Admin",
        "role": "ADMIN",
    }
    create_resp = requests.post(f"{API_BASE}/users", json=body, headers=root_headers, timeout=10)
    assert create_resp.status_code == 201
    admin_user = create_resp.json()

    admin_token = get_token(admin_user["userId"], "ADMIN")
    resp = requests.get(
        f"{API_BASE}/users/{ROOT_ADMIN_ID}", headers=auth(admin_token), timeout=5
    )
    assert resp.status_code == 403

    requests.delete(f"{API_BASE}/users/{admin_user['userId']}", headers=root_headers, timeout=10)


# ── PUT /users/{userId} ───────────────────────────────────────────────────────

def test_update_user_name(root_headers: dict, agent_user: dict) -> None:
    resp = requests.put(
        f"{API_BASE}/users/{agent_user['userId']}",
        json={"firstName": "Updated"},
        headers=root_headers,
        timeout=5,
    )
    assert resp.status_code == 200
    assert resp.json()["firstName"] == "Updated"
    assert resp.json()["role"] == "AGENT"  # role must be unchanged


def test_update_nonexistent_user_returns_404(root_headers: dict) -> None:
    resp = requests.put(
        f"{API_BASE}/users/ghost",
        json={"firstName": "X"},
        headers=root_headers,
        timeout=5,
    )
    assert resp.status_code == 404


# ── PUT /users/{userId}/role ──────────────────────────────────────────────────

def test_change_role_agent_to_admin(root_headers: dict, agent_user: dict) -> None:
    resp = requests.put(
        f"{API_BASE}/users/{agent_user['userId']}/role",
        json={"role": "ADMIN"},
        headers=root_headers,
        timeout=5,
    )
    assert resp.status_code == 200
    assert resp.json()["role"] == "ADMIN"


def test_change_role_requires_root_admin(root_headers: dict, agent_user: dict) -> None:
    # Create an ADMIN and try to change another user's role
    body = {
        "email": "temp.admin.role@scrooge.bank",
        "firstName": "T",
        "lastName": "A",
        "role": "ADMIN",
    }
    create_resp = requests.post(f"{API_BASE}/users", json=body, headers=root_headers, timeout=10)
    assert create_resp.status_code == 201
    admin_user = create_resp.json()

    admin_token = get_token(admin_user["userId"], "ADMIN")
    resp = requests.put(
        f"{API_BASE}/users/{agent_user['userId']}/role",
        json={"role": "ADMIN"},
        headers=auth(admin_token),
        timeout=5,
    )
    assert resp.status_code == 403

    requests.delete(f"{API_BASE}/users/{admin_user['userId']}", headers=root_headers, timeout=10)


def test_cannot_change_root_admin_role(root_headers: dict) -> None:
    resp = requests.put(
        f"{API_BASE}/users/{ROOT_ADMIN_ID}/role",
        json={"role": "AGENT"},
        headers=root_headers,
        timeout=5,
    )
    assert resp.status_code == 403


# ── PUT /users/{userId}/disable + /enable ────────────────────────────────────

def test_disable_and_enable_user(root_headers: dict, agent_user: dict) -> None:
    uid = agent_user["userId"]

    disable_resp = requests.put(
        f"{API_BASE}/users/{uid}/disable", headers=root_headers, timeout=5
    )
    assert disable_resp.status_code == 200
    assert disable_resp.json()["status"] == "DISABLED"

    enable_resp = requests.put(
        f"{API_BASE}/users/{uid}/enable", headers=root_headers, timeout=5
    )
    assert enable_resp.status_code == 200
    assert enable_resp.json()["status"] == "ACTIVE"


def test_cannot_disable_root_admin(root_headers: dict) -> None:
    resp = requests.put(
        f"{API_BASE}/users/{ROOT_ADMIN_ID}/disable", headers=root_headers, timeout=5
    )
    assert resp.status_code == 403


# ── DELETE /users/{userId} ────────────────────────────────────────────────────

def test_delete_user(root_headers: dict, agent_user: dict) -> None:
    uid = agent_user["userId"]

    del_resp = requests.delete(f"{API_BASE}/users/{uid}", headers=root_headers, timeout=5)
    assert del_resp.status_code == 204

    get_resp = requests.get(f"{API_BASE}/users/{uid}", headers=root_headers, timeout=5)
    assert get_resp.status_code == 404


def test_cannot_delete_root_admin(root_headers: dict) -> None:
    resp = requests.delete(
        f"{API_BASE}/users/{ROOT_ADMIN_ID}", headers=root_headers, timeout=5
    )
    assert resp.status_code == 403
