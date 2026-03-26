import json
import logging
import os
import time
from typing import Any

import boto3
from botocore.exceptions import ClientError

from src.handler import handler

logger = logging.getLogger(__name__)
logging.basicConfig(level=os.environ.get("LOG_LEVEL", "INFO"))


def _verify_ses_sender() -> None:
    """Verify the sender email in LocalStack SES on startup (local dev only)."""
    ses_endpoint = os.environ.get("SES_ENDPOINT", "")
    if not ses_endpoint:
        return  # production — SES sender must be verified in AWS console
    from src import config as email_config
    kwargs = {
        "region_name": os.environ.get("SES_REGION", "ap-southeast-1"),
        "endpoint_url": ses_endpoint,
        "aws_access_key_id": os.environ.get("AWS_ACCESS_KEY_ID", "test"),
        "aws_secret_access_key": os.environ.get("AWS_SECRET_ACCESS_KEY", "test"),
    }
    ses = boto3.client("ses", **kwargs)
    ses.verify_email_identity(EmailAddress=email_config.EMAIL_FROM)
    logger.info("SES sender verified: %s", email_config.EMAIL_FROM)


def _sqs_client() -> Any:
    kwargs = {
        "region_name": os.environ.get("SQS_REGION", os.environ.get("AWS_REGION", "ap-southeast-1")),
        "aws_access_key_id": os.environ.get("AWS_ACCESS_KEY_ID", "test"),
        "aws_secret_access_key": os.environ.get("AWS_SECRET_ACCESS_KEY", "test"),
    }

    endpoint = os.environ.get("SQS_ENDPOINT", "")
    if endpoint:
        kwargs["endpoint_url"] = endpoint

    return boto3.client("sqs", **kwargs)


def _parse_int(name: str, default: int) -> int:
    try:
        return int(os.environ.get(name, str(default)))
    except ValueError:
        return default


def _queue_name_from_url(queue_url: str) -> str:
    if not queue_url:
        return ""
    return queue_url.rstrip("/").rsplit("/", 1)[-1].strip()


def _ensure_queue_url(sqs: Any) -> str:
    configured_url = os.environ.get("EMAIL_QUEUE_URL", "").strip()
    configured_name = os.environ.get("EMAIL_QUEUE_NAME", "").strip()
    queue_name = configured_name or _queue_name_from_url(configured_url) or "email-notifications"

    try:
        response = sqs.get_queue_url(QueueName=queue_name)
        queue_url = response["QueueUrl"]
        logger.info("Using email queue: %s", queue_url)
        return queue_url
    except ClientError as exc:
        error_code = exc.response.get("Error", {}).get("Code", "")
        if error_code not in {"AWS.SimpleQueueService.NonExistentQueue", "QueueDoesNotExist"}:
            raise

    logger.warning("Email queue '%s' missing; creating it now", queue_name)
    created = sqs.create_queue(QueueName=queue_name)
    queue_url = created["QueueUrl"]
    logger.info("Created email queue: %s", queue_url)
    return queue_url


def run() -> None:
    wait_seconds = max(1, min(_parse_int("POLL_WAIT_SECONDS", 10), 20))
    max_messages = max(1, min(_parse_int("POLL_MAX_MESSAGES", 10), 10))

    _verify_ses_sender()
    sqs = _sqs_client()
    queue_url = _ensure_queue_url(sqs)
    logger.info("Email worker started. queue_url=%s", queue_url)

    while True:
        try:
            response = sqs.receive_message(
                QueueUrl=queue_url,
                MaxNumberOfMessages=max_messages,
                WaitTimeSeconds=wait_seconds,
                VisibilityTimeout=30,
            )
            messages = response.get("Messages", [])
            if not messages:
                continue

            event = {
                "Records": [
                    {
                        "messageId": msg.get("MessageId"),
                        "receiptHandle": msg.get("ReceiptHandle"),
                        "body": msg.get("Body", "{}"),
                        "attributes": msg.get("Attributes", {}),
                        "messageAttributes": msg.get("MessageAttributes", {}),
                    }
                    for msg in messages
                ]
            }

            logger.info("Received %d email message(s)", len(messages))
            handler(event, None)

            for msg in messages:
                sqs.delete_message(QueueUrl=queue_url, ReceiptHandle=msg["ReceiptHandle"])
            logger.info("Deleted %d processed message(s)", len(messages))
        except Exception as exc:
            logger.error("Email worker loop failed: %s", exc)
            time.sleep(2)


if __name__ == "__main__":
    run()
