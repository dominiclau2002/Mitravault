import json

import handler


class FakeTable:
    def __init__(self, query_responses):
        self._responses = list(query_responses)
        self.deleted = []
        self.query_calls = 0

    def query(self, **kwargs):
        self.query_calls += 1
        if self._responses:
            return self._responses.pop(0)
        return {"Items": []}

    def delete_item(self, Key):
        self.deleted.append(Key)


def _delete_event(path="/api/v1/logs/client/123", request_id="req-123"):
    return {
        "httpMethod": "DELETE",
        "path": path,
        "headers": {
            "Authorization": "Bearer token",
            "X-Erasure-Request-Id": request_id,
        },
    }


def test_delete_client_logs_success_with_pagination(monkeypatch):
    table = FakeTable(
        [
            {
                "Items": [
                    {"log_id": "log-1", "datetime": "2026-04-04T00:00:00Z"},
                    {"log_id": "log-2", "datetime": "2026-04-04T00:01:00Z"},
                ],
                "LastEvaluatedKey": {"log_id": "log-2", "datetime": "2026-04-04T00:01:00Z"},
            },
            {
                "Items": [{"log_id": "log-3", "datetime": "2026-04-04T00:02:00Z"}],
            },
        ]
    )

    monkeypatch.setattr(handler, "_get_bearer_token", lambda event: "token")
    monkeypatch.setattr(handler, "_decode_and_verify_access_token", lambda token: {"sub": "agent-1"})
    monkeypatch.setattr(handler, "_role_from_claims", lambda claims: "AGENT")
    monkeypatch.setattr(handler, "_resolve_agent_client_ids", lambda agent_id, token: ["123", "456"])
    monkeypatch.setattr(handler, "_ddb", lambda: table)

    response = handler.handler(_delete_event(), None)
    body = json.loads(response["body"])

    assert response["statusCode"] == 200
    assert body["clientId"] == "123"
    assert body["deleted"] == 3
    assert body["erasureRequestId"] == "req-123"
    assert table.query_calls == 2
    assert len(table.deleted) == 3


def test_delete_client_logs_rejects_non_agent_role(monkeypatch):
    monkeypatch.setattr(handler, "_get_bearer_token", lambda event: "token")
    monkeypatch.setattr(handler, "_decode_and_verify_access_token", lambda token: {"sub": "admin-1"})
    monkeypatch.setattr(handler, "_role_from_claims", lambda claims: "ADMIN")

    response = handler.handler(_delete_event(), None)
    body = json.loads(response["body"])

    assert response["statusCode"] == 403
    assert body["message"] == "Role not permitted"


def test_delete_client_logs_rejects_non_owned_client(monkeypatch):
    monkeypatch.setattr(handler, "_get_bearer_token", lambda event: "token")
    monkeypatch.setattr(handler, "_decode_and_verify_access_token", lambda token: {"sub": "agent-1"})
    monkeypatch.setattr(handler, "_role_from_claims", lambda claims: "AGENT")
    monkeypatch.setattr(handler, "_resolve_agent_client_ids", lambda agent_id, token: ["456"])

    response = handler.handler(_delete_event(), None)
    body = json.loads(response["body"])

    assert response["statusCode"] == 403
    assert body["message"] == "Forbidden"


def test_delete_client_logs_invalid_path_returns_400(monkeypatch):
    monkeypatch.setattr(handler, "_get_bearer_token", lambda event: "token")
    monkeypatch.setattr(handler, "_decode_and_verify_access_token", lambda token: {"sub": "agent-1"})
    monkeypatch.setattr(handler, "_role_from_claims", lambda claims: "AGENT")

    response = handler.handler(_delete_event(path="/api/v1/logs/client/"), None)
    body = json.loads(response["body"])

    assert response["statusCode"] == 400
    assert body["message"] == "Invalid client log-delete path"


def test_delete_unknown_logs_path_returns_404():
    event = {
        "httpMethod": "DELETE",
        "path": "/api/v1/logs/unknown/123",
        "headers": {"Authorization": "Bearer token"},
    }
    response = handler.handler(event, None)
    body = json.loads(response["body"])

    assert response["statusCode"] == 404
    assert body["message"] == "Not found"
