"""Local SQS consumer that invokes logging-lambda handler in a loop.

This is only for local docker-compose development where SQS does not
automatically trigger Lambda invocations.
"""

from __future__ import annotations

import logging
import os
import time
from typing import Any

import boto3

import handler as logging_handler


logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
logger = logging.getLogger("logging-lambda-local-consumer")


def _required_env(name: str) -> str:
    value = os.environ.get(name, "").strip()
    if not value:
        raise RuntimeError(f"Missing required environment variable: {name}")
    return value


def _sqs_client() -> Any:
    region = os.environ.get("AWS_REGION") or os.environ.get("AWS_DEFAULT_REGION") or "ap-southeast-1"
    endpoint = os.environ.get("SQS_ENDPOINT", "").strip() or None
    kwargs: dict[str, Any] = {"region_name": region}
    if endpoint:
        kwargs["endpoint_url"] = endpoint
    # LocalStack accepts test credentials.
    kwargs["aws_access_key_id"] = os.environ.get("AWS_ACCESS_KEY_ID", "test")
    kwargs["aws_secret_access_key"] = os.environ.get("AWS_SECRET_ACCESS_KEY", "test")
    return boto3.client("sqs", **kwargs)


def main() -> None:
    queue_url = _required_env("LOG_SQS_QUEUE_URL")
    sqs = _sqs_client()
    logger.info("Starting local logging consumer for queue=%s", queue_url)

    while True:
        response = sqs.receive_message(
            QueueUrl=queue_url,
            MaxNumberOfMessages=10,
            WaitTimeSeconds=20,
            VisibilityTimeout=30,
        )
        messages = response.get("Messages", [])
        if not messages:
            continue

        records = [
            {"messageId": msg.get("MessageId", ""), "body": msg.get("Body", "")}
            for msg in messages
        ]
        deleted = 0
        failed = 0
        for msg, record in zip(messages, records):
            result = logging_handler.handler({"Records": [record]}, None) or {}
            msg_failed = int(result.get("failed", 0))
            if msg_failed == 0:
                receipt_handle = msg.get("ReceiptHandle")
                if receipt_handle:
                    sqs.delete_message(QueueUrl=queue_url, ReceiptHandle=receipt_handle)
                    deleted += 1
            else:
                failed += 1

        logger.info(
            "Processed batch=%d deleted=%d failed=%d",
            len(messages),
            deleted,
            failed,
        )
        time.sleep(0.1)


if __name__ == "__main__":
    main()
