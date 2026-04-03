import json
import logging
from src.email_sender import send_email

logger = logging.getLogger()
logger.setLevel(logging.INFO)


def handler(event, context):
    """
    SQS-triggered Lambda entry point.

    Each SQS record body must be a JSON object:
      - to      (str): recipient email address
      - subject (str): email subject line
      - body    (str): plain text email body

    Failures are non-fatal - a bad record is logged and skipped so it does
    not block delivery to the rest of the batch.
    """
    for record in event.get("Records", []):
        message_id = record.get("messageId", "unknown")
        try:
            payload = json.loads(record["body"])
            send_email(
                to=payload["to"],
                subject=payload["subject"],
                body=payload["body"],
            )
            logger.info("Email sent messageId=%s", message_id)
        except Exception as e:
            logger.error(
                "Failed to process email record messageId=%s errorType=%s error=%s",
                message_id,
                type(e).__name__,
                e,
            )
