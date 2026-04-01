import json
import logging
import os
import time

import boto3
from boto3.dynamodb.conditions import Key

logger = logging.getLogger()
logger.setLevel(logging.INFO)

# Clients initialised at module level — reused across warm invocations
_bedrock  = boto3.client("bedrock-runtime", region_name="ap-southeast-1")
_sqs      = boto3.client("sqs")
_dynamodb = boto3.resource("dynamodb")

_OUTPUT_QUEUE_URL            = os.environ["SQS_QUEUE_EMAIL_NOTIFICATIONS_URL"]
_PERMANENT_ERRORS_QUEUE_URL  = os.environ["SQS_QUEUE_FRAUD_PERMANENT_ERRORS_URL"]
_TRANSACTIONS_TABLE          = os.environ["DYNAMODB_TABLE_TRANSACTIONS"]
_USERS_TABLE                 = os.environ["DYNAMODB_TABLE_USERS"]
_MODEL_ID           = "global.anthropic.claude-haiku-4-5-20251001-v1:0"

_SIGNAL_DESCRIPTIONS = {
    "Z_SCORE":   "an unusually large transaction amount (>3 standard deviations above client baseline)",
    "VELOCITY":  "an abnormally high transaction rate (>5 transactions in the past hour)",
    "GEO_SHIFT": "a transaction country not seen in this client's recent history",
}


class _PermanentError(Exception):
    """Raised for data errors that will never succeed on retry.
    The message is logged as PERMANENT_ERROR and consumed — not re-raised to SQS.
    """


def handler(event, context):
    """
    SQS-triggered entry point. batch_size=1, so Records always contains one item.

    Input (from fraud_notification queue):
        { "transactionId": str, "clientId": str, "riskScore": int, "signals": str }

    Output (to email_notifications queue):
        { "to": str, "subject": str, "body": str }
    """
    for record in event["Records"]:
        body = json.loads(record["body"])
        transaction_id = body.get("transactionId", "unknown")

        try:
            agent_email, tx_item = _lookup_agent_and_transaction(transaction_id)
            explanation = _generate_explanation(body, tx_item)
            _store_explanation(tx_item, explanation)
            email_msg   = _format_email(body, explanation, agent_email, tx_item)
        except _PermanentError as exc:
            # Publish to permanent errors queue for ops visibility, then consume.
            # Do NOT re-raise — SQS deletes this message after Lambda returns cleanly.
            logger.error("PERMANENT_ERROR transactionId=%s reason=%s", transaction_id, exc)
            _sqs.send_message(
                QueueUrl=_PERMANENT_ERRORS_QUEUE_URL,
                MessageBody=json.dumps({
                    "originalPayload": body,
                    "reason": str(exc),
                }),
            )
            return
        except Exception as exc:
            logger.error("TRANSIENT_ERROR transactionId=%s: %s", transaction_id, exc)
            raise  # re-raise → SQS retry; DLQ catches after 3 attempts

        _sqs.send_message(QueueUrl=_OUTPUT_QUEUE_URL, MessageBody=json.dumps(email_msg))
        logger.info("Fraud alert email queued for transactionId=%s → agent=%s",
                    transaction_id, agent_email)


def _lookup_agent_and_transaction(transaction_id: str) -> tuple:
    """
    Resolves transactionId → (agent_email, tx_item) via two DynamoDB lookups.

    Returns the full transaction item so the caller can include raw metrics
    (amount, country, date, type) in the email without an extra round-trip.

    Transactions table has composite key (transaction_id + timestamp).
    We only have transaction_id from the SQS payload, so we use Query
    on the hash key alone. transaction_id is a UUID so exactly one item
    is returned. agent_id is written by S3 ingest and preserved by
    FraudDetectionHandler via mergePreservedFieldsFromExistingRow().

    Users table PK is userId. agent_id == userId in the users table.
    """
    tx_table = _dynamodb.Table(_TRANSACTIONS_TABLE)
    result   = tx_table.query(
        KeyConditionExpression=Key("transaction_id").eq(transaction_id),
        Limit=1,
    )
    items = result.get("Items", [])
    if not items:
        raise _PermanentError(f"Transaction {transaction_id} not found in DynamoDB")

    tx_item  = items[0]
    agent_id = tx_item.get("agent_id")
    if not agent_id:
        raise _PermanentError(f"Transaction {transaction_id} has no agent_id attribute")

    users_table = _dynamodb.Table(_USERS_TABLE)
    user_item   = users_table.get_item(Key={"userId": agent_id}).get("Item", {})

    email = user_item.get("email")
    if not email:
        raise _PermanentError(f"User {agent_id} has no email attribute")

    return email, tx_item


def _store_explanation(tx_item: dict, explanation: str) -> None:
    """Writes aiExplanation + aiExplanationGeneratedAt back onto the transaction item."""
    tx_table = _dynamodb.Table(_TRANSACTIONS_TABLE)
    tx_table.update_item(
        Key={
            "transaction_id": tx_item["transaction_id"],
            "timestamp": tx_item["timestamp"],
        },
        UpdateExpression="SET aiExplanation = :exp, aiExplanationGeneratedAt = :ts",
        ExpressionAttributeValues={
            ":exp": explanation,
            ":ts": int(time.time() * 1000),
        },
    )
    logger.info("Stored AI explanation on transactionId=%s", tx_item["transaction_id"])


def _generate_explanation(data: dict, tx_item: dict) -> str:
    signals     = [s.strip() for s in data.get("signals", "").split(",") if s.strip()]
    signal_text = "; ".join(str(_SIGNAL_DESCRIPTIONS.get(s, s)) for s in signals) if signals else "none"
    tx_type_label = {"D": "Debit", "C": "Credit"}.get(tx_item.get("type", ""), tx_item.get("type", "N/A"))

    system_prompts = [
        {"text": (
            "You are an expert fraud analyst at a global bank, "
            "specialising in explaining fraud detection system outputs to bank agents."
        )}
    ]

    user_message = {
        "role": "user",
        "content": [{"text": (
            f"CONTEXT:\n"
            f"- Transaction ID: {data['transactionId']}\n"
            f"- Client ID: {data['clientId']}\n"
            f"- Risk score: {data.get('riskScore', 0)}/100 (scored by the fraud detection system)\n"
            f"- Triggered signals: {signal_text}.\n"
            f"- Amount: {tx_item.get('amount', 'N/A')}\n"
            f"- Country: {tx_item.get('country', 'N/A')}\n"
            f"- Date: {tx_item.get('date', 'N/A')}\n"
            f"- Transaction type: {tx_type_label}\n\n"

            f"TASK:\n"
            f"Write a concise 2–3 sentence, plain-English explanation for a bank agent that:\n"
            f"- Cites the actual transaction values (amount, country, date) when describing what was detected, and\n"
            f"- Assesses whether each triggered signal looks like a genuine fraud indicator or a plausible "
            f"false positive, given the specific transaction characteristics.\n\n"

            f"GUIDELINES:\n"
            f"- Your explanation must be based strictly on the three fraud signals described in "
            f"the REFERENCE section below. Do not invent new signals, rules, or thresholds.\n"
            f"- Do not include disclaimers, caveats, or recommended next steps (e.g., 'please investigate further').\n"
            f"- Do not add summaries like 'In conclusion' or 'Overall'.\n"
            f"- Keep the explanation in plain English, 2–3 short sentences, with no markdown.\n\n"

            f"REFERENCE: Credible fraud detection methods behind the signals\n"
            f"1. Z_SCORE (unusually large transaction amount)\n"
            f"   - The Z-score is a standard statistical method that measures how many standard deviations "
            f"a transaction amount is above or below the client's typical transaction amount.\n"
            f"   - In fraud detection, transactions more than ~3 standard deviations above the client's "
            f"baseline are treated as potential outliers, which may indicate account takeover, card-testing, "
            f"or unusual spending behavior.\n"
            f"   - This signal flags transactions that are unusually large compared with the client's "
            f"normal spending pattern, even if the absolute amount is not high.\n\n"

            f"2. VELOCITY (abnormally high transaction rate)\n"
            f"   - Velocity checks are a standard fraud-prevention technique that count how many "
            f"transactions occur within a short time window (for example, 1 hour) and compare "
            f"that count against a baseline.\n"
            f"   - A high velocity of transactions in a short period is often associated with card-testing "
            f"attacks (many small transactions on a stolen card) or rapid account-takeover attempts.\n"
            f"   - This signal flags situations where the transaction rate is abnormally high relative "
            f"to the client's normal behavior.\n\n"

            f"3. GEO_SHIFT (transaction country not seen in recent history)\n"
            f"   - Geolocation-based fraud detection flags transactions that occur in a country not "
            f"seen in the client's recent transaction history or outside their usual geographic pattern.\n"
            f"   - Such a shift may indicate that the transaction is being originated from a location "
            f"that differs from where the client normally lives or banks, which can be a sign of "
            f"account takeover or card-use in a foreign jurisdiction.\n"
            f"   - This signal flags transactions where the country of origin is inconsistent with "
            f"the client's typical location pattern.\n\n"

            f"OUTPUT:\n"
            f"Return exactly 2–3 sentences in the following structure, with no markdown or extra text:\n"
            f"- Sentence 1: State which signal(s) were triggered and cite the actual values "
            f"(e.g. the specific amount, country, or rate) that caused the flag.\n"
            f"- Sentence 2: Assess whether this looks like a genuine fraud risk or a plausible false positive, "
            f"grounded in what these specific values suggest in a fraud context.\n"
            f"- Sentence 3 (include only if multiple signals were triggered): Explain how the combination "
            f"of signals and transaction characteristics compounds or mitigates the overall risk.\n"
            f"Do not repeat the REFERENCE text verbatim; reason from the actual transaction data."
        )}],
    }

    response = _bedrock.converse(
        modelId=_MODEL_ID,
        messages=[user_message],
        system=system_prompts,
        inferenceConfig={"maxTokens": 250, "temperature": 0.1},
    )
    return response["output"]["message"]["content"][0]["text"].strip()


def _format_email(data: dict, explanation: str, agent_email: str, tx_item: dict) -> dict:
    tx_type_label = {"D": "Debit", "C": "Credit"}.get(tx_item.get("type", ""), tx_item.get("type", "N/A"))
    return {
        "to":      agent_email,
        "subject": f"Fraud Alert: Transaction {data['transactionId']} (Risk Score: {data['riskScore']}/100)",
        "body": (
            f"Dear Agent,\n\n"
            f"A potentially fraudulent transaction has been flagged for your review.\n\n"
            f"--- TRANSACTION DETAILS ---\n"
            f"Transaction ID : {data['transactionId']}\n"
            f"Account ID     : {tx_item.get('account_id', 'N/A')}\n"
            f"Client ID      : {data['clientId']}\n"
            f"Date           : {tx_item.get('date', 'N/A')}\n"
            f"Type           : {tx_type_label}\n"
            f"Amount         : {tx_item.get('amount', 'N/A')}\n"
            f"Country        : {tx_item.get('country', 'N/A')}\n"
            f"Status         : {tx_item.get('status', 'N/A')}\n\n"
            f"--- FRAUD DETECTION ---\n"
            f"Risk Score     : {data['riskScore']}/100\n"
            f"Signals        : {data.get('signals', '')}\n\n"
            f"--- AI EXPLANATION ---\n"
            f"{explanation}\n\n"
            f"Scrooge Global Bank — Fraud Detection System"
        ),
    }


