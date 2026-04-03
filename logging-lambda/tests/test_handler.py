"""Unit tests for the Logging Lambda handler.

Uses moto to mock DynamoDB — no real AWS credentials required.
Run from repo root: pytest logging-lambda/tests/
"""

from __future__ import annotations

import json
import uuid
import time

import boto3
import pytest
import handler
from moto import mock_aws


TABLE_NAME = "test-logs"


@pytest.fixture(autouse=True)
def aws_env(monkeypatch):
    monkeypatch.setenv("AWS_ACCESS_KEY_ID", "test")
    monkeypatch.setenv("AWS_SECRET_ACCESS_KEY", "test")
    monkeypatch.setenv("AWS_DEFAULT_REGION", "ap-southeast-1")
    monkeypatch.setenv("DYNAMODB_TABLE_LOGS", TABLE_NAME)
    # Reload so handler picks up the env var change
    import importlib
    importlib.reload(handler)


@mock_aws
def _make_table():
    ddb = boto3.resource("dynamodb", region_name="ap-southeast-1")
    table = ddb.create_table(
        TableName=TABLE_NAME,
        BillingMode="PAY_PER_REQUEST",
        KeySchema=[
            {"AttributeName": "log_id", "KeyType": "HASH"},
            {"AttributeName": "datetime", "KeyType": "RANGE"},
        ],
        AttributeDefinitions=[
            {"AttributeName": "log_id", "AttributeType": "S"},
            {"AttributeName": "datetime", "AttributeType": "S"},
            {"AttributeName": "client_id", "AttributeType": "S"},
        ],
        GlobalSecondaryIndexes=[
            {
                "IndexName": "ClientIndex",
                "KeySchema": [
                    {"AttributeName": "client_id", "KeyType": "HASH"},
                    {"AttributeName": "datetime", "KeyType": "RANGE"},
                ],
                "Projection": {"ProjectionType": "ALL"},
            }
        ],
    )
    table.wait_until_exists()
    return table


def _sqs_event(*messages: dict) -> dict:
    return {
        "Records": [
            {"messageId": str(uuid.uuid4()), "body": json.dumps(msg)}
            for msg in messages
        ]
    }


@mock_aws
def test_client_service_create_log():
    """Client-service CREATE message (Long clientId) is written correctly."""
    _make_table()
    msg = {
        "id": "log-001",
        "crudType": "CREATE",
        "changes": [],
        "agentId": "agent-sub-abc",
        "adminId": "admin-sub-123",
        "clientId": 42,
        "eventTimestamp": "2026-03-29T10:00:00Z",
    }
    handler.handler(_sqs_event(msg), None)

    table = boto3.resource("dynamodb", region_name="ap-southeast-1").Table(TABLE_NAME)
    item = table.get_item(Key={"log_id": "log-001", "datetime": "2026-03-29T10:00:00Z"})["Item"]

    assert item["log_id"] == "log-001"
    assert item["client_id"] == "42"
    assert item["crud_type"] == "CREATE"
    assert item["agent_id"] == "agent-sub-abc"
    assert item["admin_id"] == "admin-sub-123"
    assert item["changes"] == "[]"
    assert "expires_at" in item


@mock_aws
def test_account_service_delete_log():
    """Account-service DELETE message (String UUID clientId) is written correctly."""
    _make_table()
    client_uuid = str(uuid.uuid4())
    msg = {
        "id": "log-002",
        "crudType": "DELETE",
        "changes": [],
        "agentId": "agent-sub-xyz",
        "clientId": client_uuid,
        "eventTimestamp": "2026-03-29T11:00:00Z",
    }
    handler.handler(_sqs_event(msg), None)

    table = boto3.resource("dynamodb", region_name="ap-southeast-1").Table(TABLE_NAME)
    item = table.get_item(Key={"log_id": "log-002", "datetime": "2026-03-29T11:00:00Z"})["Item"]

    assert item["client_id"] == client_uuid
    assert item["crud_type"] == "DELETE"


@mock_aws
def test_update_log_with_changes():
    """UPDATE message with masked field changes is stored as JSON string."""
    _make_table()
    changes = [
        {"field": "FIRST_NAME", "before": "J***", "after": "J***"},
        {"field": "EMAIL", "before": "j***@e***.com", "after": "n***@e***.com"},
    ]
    msg = {
        "id": "log-003",
        "crudType": "UPDATE",
        "changes": changes,
        "agentId": "agent-sub-abc",
        "clientId": 99,
        "eventTimestamp": "2026-03-29T12:00:00Z",
    }
    handler.handler(_sqs_event(msg), None)

    table = boto3.resource("dynamodb", region_name="ap-southeast-1").Table(TABLE_NAME)
    item = table.get_item(Key={"log_id": "log-003", "datetime": "2026-03-29T12:00:00Z"})["Item"]

    stored_changes = json.loads(item["changes"])
    assert len(stored_changes) == 2
    assert stored_changes[0]["field"] == "FIRST_NAME"


@mock_aws
def test_sink_masks_raw_pii_in_changes_before_persist():
    """Raw sensitive values are masked at sink before storing in DynamoDB."""
    _make_table()
    msg = {
        "id": "log-004",
        "crudType": "UPDATE",
        "changes": [
            {"field": "email", "before": None, "after": "sensitive@example.com"},
            {"field": "phone", "before": "6588889999", "after": "6599990000"},
            {"field": "address", "before": "1 Main St", "after": "2 Main St"},
            {"field": "dateOfBirth", "before": "1990-02-14", "after": "1991-03-15"},
            {"field": "postalCode", "before": "123456", "after": "654321"},
        ],
        "agentId": "agent-sub-abc",
        "clientId": 100,
        "eventTimestamp": "2026-03-29T12:30:00Z",
    }
    handler.handler(_sqs_event(msg), None)

    table = boto3.resource("dynamodb", region_name="ap-southeast-1").Table(TABLE_NAME)
    item = table.get_item(Key={"log_id": "log-004", "datetime": "2026-03-29T12:30:00Z"})["Item"]

    stored_raw = item["changes"]
    assert "sensitive@example.com" not in stored_raw
    assert "6588889999" not in stored_raw
    assert "1 Main St" not in stored_raw
    assert "1990-02-14" not in stored_raw
    assert "123456" not in stored_raw

    stored_changes = json.loads(stored_raw)
    fields = {c["field"] for c in stored_changes}
    assert {"EMAIL", "PHONE", "ADDRESS", "DATE_OF_BIRTH", "POSTAL_CODE"} <= fields


@mock_aws
def test_non_list_changes_are_normalized_to_empty():
    _make_table()
    msg = {
        "id": "log-005",
        "crudType": "UPDATE",
        "changes": {"field": "EMAIL", "before": "a@example.com", "after": "b@example.com"},
        "agentId": "agent-sub-abc",
        "clientId": 88,
        "eventTimestamp": "2026-03-29T12:45:00Z",
    }
    handler.handler(_sqs_event(msg), None)
    table = boto3.resource("dynamodb", region_name="ap-southeast-1").Table(TABLE_NAME)
    item = table.get_item(Key={"log_id": "log-005", "datetime": "2026-03-29T12:45:00Z"})["Item"]
    assert item["changes"] == "[]"


@mock_aws
def test_batch_of_multiple_records():
    """All records in a batch are written independently."""
    _make_table()
    msgs = [
        {
            "id": f"log-{i:03d}",
            "crudType": "READ",
            "changes": [],
            "agentId": "a",
            "clientId": i,
            "eventTimestamp": f"2026-03-29T{10 + i:02d}:00:00Z",
        }
        for i in range(5)
    ]
    handler.handler(_sqs_event(*msgs), None)

    table = boto3.resource("dynamodb", region_name="ap-southeast-1").Table(TABLE_NAME)
    for i, msg in enumerate(msgs):
        item = table.get_item(Key={"log_id": msg["id"], "datetime": msg["eventTimestamp"]})["Item"]
        assert item["crud_type"] == "READ"
        assert item["client_id"] == str(i)


@mock_aws
def test_malformed_record_does_not_block_batch():
    """A malformed record is skipped; valid records in the same batch still land."""
    _make_table()
    good_msg = {
        "id": "log-good",
        "crudType": "CREATE",
        "changes": [],
        "agentId": "agent-sub",
        "clientId": 1,
        "eventTimestamp": "2026-03-29T10:00:00Z",
    }
    event = {
        "Records": [
            {"messageId": "bad-id", "body": "not-valid-json{{{{"},
            {"messageId": "good-id", "body": json.dumps(good_msg)},
        ]
    }
    handler.handler(event, None)

    table = boto3.resource("dynamodb", region_name="ap-southeast-1").Table(TABLE_NAME)
    item = table.get_item(Key={"log_id": "log-good", "datetime": "2026-03-29T10:00:00Z"})["Item"]
    assert item["crud_type"] == "CREATE"


@mock_aws
def test_malformed_record_log_does_not_echo_raw_body(caplog):
    _make_table()
    raw_payload = "private@example.com phone=6588889999 not-valid-json"
    event = {"Records": [{"messageId": "bad-id", "body": raw_payload}]}

    with caplog.at_level("ERROR"):
        handler.handler(event, None)

    combined = " | ".join(caplog.messages)
    assert "private@example.com" not in combined
    assert "6588889999" not in combined
    assert "messageId=bad-id" in combined
    assert "errorType=" in combined


@mock_aws
def test_missing_id_generates_uuid():
    """When message has no 'id', handler generates a UUID for log_id."""
    _make_table()
    msg = {
        "crudType": "READ",
        "changes": [],
        "agentId": "agent-sub",
        "clientId": 5,
        "eventTimestamp": "2026-03-29T10:00:00Z",
    }
    handler.handler(_sqs_event(msg), None)

    table = boto3.resource("dynamodb", region_name="ap-southeast-1").Table(TABLE_NAME)
    result = table.scan()
    assert result["Count"] == 1
    assert len(result["Items"][0]["log_id"]) == 36


@mock_aws
def test_ttl_is_approximately_one_year():
    """TTL attribute is set to roughly 1 year from now."""
    _make_table()
    msg = {
        "id": "log-ttl",
        "crudType": "CREATE",
        "changes": [],
        "agentId": "agent-sub",
        "clientId": 1,
        "eventTimestamp": "2026-03-29T10:00:00Z",
    }
    before = int(time.time())
    handler.handler(_sqs_event(msg), None)
    after = int(time.time())

    table = boto3.resource("dynamodb", region_name="ap-southeast-1").Table(TABLE_NAME)
    item = table.get_item(Key={"log_id": "log-ttl", "datetime": "2026-03-29T10:00:00Z"})["Item"]

    expires_at = int(item["expires_at"])
    one_year_seconds = 365 * 24 * 60 * 60
    assert before + one_year_seconds <= expires_at <= after + one_year_seconds + 5
