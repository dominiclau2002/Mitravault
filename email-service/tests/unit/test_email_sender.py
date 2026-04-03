import json
from src.email_sender import send_email
from src import handler


def test_send_email_succeeds(ses) -> None:
    send_email(
        to="recipient@example.com",
        subject="Test Subject",
        body="Hello, this is a test.",
    )
    assert ses.get_send_quota()["SentLast24Hours"] == 1.0


def test_send_multiple_emails(ses) -> None:
    send_email(to="a@example.com", subject="S1", body="B1")
    send_email(to="b@example.com", subject="S2", body="B2")
    assert ses.get_send_quota()["SentLast24Hours"] == 2.0


def test_handler_processes_batch(ses) -> None:
    event = {
        "Records": [
            {"body": json.dumps({"to": "a@example.com", "subject": "S1", "body": "B1"})},
            {"body": json.dumps({"to": "b@example.com", "subject": "S2", "body": "B2"})},
        ]
    }
    handler.handler(event, None)
    assert ses.get_send_quota()["SentLast24Hours"] == 2.0


def test_handler_skips_bad_record_and_continues(ses) -> None:
    """A malformed record must not stop delivery to the rest of the batch."""
    event = {
        "Records": [
            {"body": "not-valid-json"},
            {"body": json.dumps({"to": "ok@example.com", "subject": "S", "body": "B"})},
        ]
    }
    handler.handler(event, None)
    assert ses.get_send_quota()["SentLast24Hours"] == 1.0


def test_handler_empty_batch(ses) -> None:
    handler.handler({"Records": []}, None)
    assert ses.get_send_quota()["SentLast24Hours"] == 0.0


def test_handler_error_log_omits_raw_body_and_includes_message_id(ses, caplog) -> None:
    raw_body = "private@example.com secret email body not-valid-json"
    event = {"Records": [{"messageId": "m-123", "body": raw_body}]}

    with caplog.at_level("ERROR"):
        handler.handler(event, None)

    combined = " | ".join(caplog.messages)
    assert "private@example.com" not in combined
    assert "secret email body" not in combined
    assert "messageId=m-123" in combined
    assert "errorType=" in combined
