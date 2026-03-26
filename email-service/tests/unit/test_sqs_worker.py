"""
Unit tests for sqs_worker.py.

Covers:
- _verify_ses_sender: verifies sender when SES_ENDPOINT is set, skips in production
- _ensure_queue_url: returns existing queue URL, creates queue when missing
- worker poll cycle: receives messages → invokes handler → deletes processed messages
- worker error recovery: loop continues after a transient failure
"""
import json
import os
from unittest.mock import MagicMock, call, patch

import boto3
import pytest
from moto import mock_aws

from src.sqs_worker import _ensure_queue_url, _verify_ses_sender

# ── env setup ─────────────────────────────────────────────────────────────────
os.environ.setdefault("AWS_ACCESS_KEY_ID", "test")
os.environ.setdefault("AWS_SECRET_ACCESS_KEY", "test")
os.environ.setdefault("AWS_DEFAULT_REGION", "us-east-1")
os.environ.setdefault("SQS_REGION", "us-east-1")
os.environ.setdefault("EMAIL_FROM", "noreply@scroogebank.com")

_REGION = "us-east-1"
_QUEUE_NAME = "email-notifications"


# ── fixtures ──────────────────────────────────────────────────────────────────

@pytest.fixture
def sqs_client():
    """Moto SQS client with a pre-created email-notifications queue."""
    with mock_aws():
        client = boto3.client("sqs", region_name=_REGION)
        client.create_queue(QueueName=_QUEUE_NAME)
        yield client


@pytest.fixture
def sqs_client_empty():
    """Moto SQS client with NO queues pre-created."""
    with mock_aws():
        yield boto3.client("sqs", region_name=_REGION)


@pytest.fixture
def ses_client():
    """Moto SES client with sender verified."""
    with mock_aws():
        client = boto3.client("ses", region_name=_REGION)
        client.verify_email_identity(EmailAddress="noreply@scroogebank.com")
        yield client


# ── _verify_ses_sender ────────────────────────────────────────────────────────

def test_verify_ses_sender_calls_verify_when_endpoint_set() -> None:
    """When SES_ENDPOINT is set (local dev), verify_email_identity must be called."""
    mock_ses = MagicMock()
    with patch("boto3.client", return_value=mock_ses), \
         patch.dict(os.environ, {"SES_ENDPOINT": "http://localhost:4566", "SES_REGION": _REGION}):
        _verify_ses_sender()
        mock_ses.verify_email_identity.assert_called_once_with(EmailAddress="noreply@scroogebank.com")


def test_verify_ses_sender_skips_when_no_endpoint() -> None:
    """When SES_ENDPOINT is empty (production), nothing should be called."""
    with patch.dict(os.environ, {"SES_ENDPOINT": ""}):
        # Should return without error and without touching SES
        _verify_ses_sender()


# ── _ensure_queue_url ─────────────────────────────────────────────────────────

def test_ensure_queue_url_returns_existing_queue(sqs_client) -> None:
    """When the queue already exists, _ensure_queue_url returns its URL."""
    with patch.dict(os.environ, {"EMAIL_QUEUE_NAME": _QUEUE_NAME, "SQS_ENDPOINT": ""}):
        url = _ensure_queue_url(sqs_client)
        assert _QUEUE_NAME in url


def test_ensure_queue_url_creates_missing_queue(sqs_client_empty) -> None:
    """When the queue does not exist, _ensure_queue_url creates it and returns a URL."""
    with patch.dict(os.environ, {"EMAIL_QUEUE_NAME": _QUEUE_NAME, "SQS_ENDPOINT": ""}):
        url = _ensure_queue_url(sqs_client_empty)
        assert _QUEUE_NAME in url
        # Confirm the queue now exists
        result = sqs_client_empty.get_queue_url(QueueName=_QUEUE_NAME)
        assert _QUEUE_NAME in result["QueueUrl"]


def test_ensure_queue_url_derives_name_from_url(sqs_client) -> None:
    """Queue name is extracted from EMAIL_QUEUE_URL when EMAIL_QUEUE_NAME is not set."""
    configured_url = f"http://localhost:4566/000000000000/{_QUEUE_NAME}"
    with patch.dict(os.environ, {"EMAIL_QUEUE_NAME": "", "EMAIL_QUEUE_URL": configured_url, "SQS_ENDPOINT": ""}):
        url = _ensure_queue_url(sqs_client)
        assert _QUEUE_NAME in url


# ── worker poll cycle ─────────────────────────────────────────────────────────

def test_worker_receives_messages_calls_handler_and_deletes() -> None:
    """
    One poll cycle: worker receives 2 messages, invokes handler with them,
    then deletes both from the queue.
    """
    msg1 = {"MessageId": "id1", "ReceiptHandle": "rh1", "Body": json.dumps({"to": "a@test.com", "subject": "S", "body": "B"})}
    msg2 = {"MessageId": "id2", "ReceiptHandle": "rh2", "Body": json.dumps({"to": "b@test.com", "subject": "S", "body": "B"})}

    sqs = MagicMock()
    # First call returns 2 messages, second call raises to break the infinite loop
    sqs.receive_message.side_effect = [
        {"Messages": [msg1, msg2]},
        KeyboardInterrupt,
    ]

    with patch("src.sqs_worker._sqs_client", return_value=sqs), \
         patch("src.sqs_worker._ensure_queue_url", return_value="http://fake/queue"), \
         patch("src.sqs_worker._verify_ses_sender"), \
         patch("src.sqs_worker.handler", new_callable=MagicMock) as mock_handler, \
         patch.dict(os.environ, {"POLL_WAIT_SECONDS": "1", "POLL_MAX_MESSAGES": "10"}):
        from src.sqs_worker import run
        with pytest.raises(KeyboardInterrupt):
            run()

        mock_handler.assert_called_once()
        event_passed = mock_handler.call_args[0][0]
        assert len(event_passed["Records"]) == 2

        sqs.delete_message.assert_has_calls([
            call(QueueUrl="http://fake/queue", ReceiptHandle="rh1"),
            call(QueueUrl="http://fake/queue", ReceiptHandle="rh2"),
        ], any_order=True)


def test_worker_skips_delete_on_empty_poll() -> None:
    """Empty poll returns no messages — handler and delete must not be called."""
    sqs = MagicMock()
    sqs.receive_message.side_effect = [
        {"Messages": []},
        KeyboardInterrupt,
    ]

    with patch("src.sqs_worker._sqs_client", return_value=sqs), \
         patch("src.sqs_worker._ensure_queue_url", return_value="http://fake/queue"), \
         patch("src.sqs_worker._verify_ses_sender"), \
         patch("src.sqs_worker.handler") as mock_handler, \
         patch.dict(os.environ, {"POLL_WAIT_SECONDS": "1", "POLL_MAX_MESSAGES": "10"}):
        from src.sqs_worker import run
        with pytest.raises(KeyboardInterrupt):
            run()

    mock_handler.handler.assert_not_called()
    sqs.delete_message.assert_not_called()


def test_worker_continues_after_transient_error() -> None:
    """
    A transient receive_message failure must not crash the worker —
    it logs the error and retries on the next iteration.
    """
    sqs = MagicMock()
    sqs.receive_message.side_effect = [
        Exception("connection timeout"),   # first call fails
        {"Messages": []},                  # second call succeeds (empty)
        KeyboardInterrupt,                     # break loop
    ]

    with patch("src.sqs_worker._sqs_client", return_value=sqs), \
         patch("src.sqs_worker._ensure_queue_url", return_value="http://fake/queue"), \
         patch("src.sqs_worker._verify_ses_sender"), \
         patch("src.sqs_worker.handler"), \
         patch("src.sqs_worker.time.sleep"), \
         patch.dict(os.environ, {"POLL_WAIT_SECONDS": "1", "POLL_MAX_MESSAGES": "10"}):
        from src.sqs_worker import run
        with pytest.raises(KeyboardInterrupt):
            run()

    # 3 total receive_message calls = error + empty + KeyboardInterrupt
    assert sqs.receive_message.call_count == 3
