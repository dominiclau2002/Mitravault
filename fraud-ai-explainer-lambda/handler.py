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
_MODEL_ID                    = "global.anthropic.claude-haiku-4-5-20251001-v1:0"

_HISTORY_LIMIT = 30  # Number of past transactions to include as context for the AI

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

    Flow:
        1. Look up the transaction and agent in DynamoDB.
        2. Fetch the client's recent transaction history from DynamoDB.
        3. Call Bedrock to analyse whether the transaction is genuinely fraudulent,
           given the rule-based signals AND the client's history.
        4. Write the AI decision (APPROVED or PENDING_REVIEW) + explanation back
           onto the transaction item.
        5. Only send an email alert if the AI confirms PENDING_REVIEW.
           If Bedrock fails, the exception is re-raised so SQS retries; the transaction
           remains in PENDING_REVIEW (safe default).
    """
    for record in event["Records"]:
        body = json.loads(record["body"])
        transaction_id = body.get("transactionId", "unknown")

        try:
            agent_email, tx_item = _lookup_agent_and_transaction(transaction_id)
            history              = _fetch_transaction_history(
                tx_item["client_id"], exclude_transaction_id=transaction_id
            )
            decision, explanation = _analyse_with_ai(body, tx_item, history)
            _store_ai_result(tx_item, decision, explanation)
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

        if decision == "PENDING_REVIEW":
            email_msg = _format_email(body, explanation, agent_email, tx_item)
            _sqs.send_message(QueueUrl=_OUTPUT_QUEUE_URL, MessageBody=json.dumps(email_msg))
            logger.info("Fraud alert email queued for transactionId=%s → agent=%s",
                        transaction_id, agent_email)
        else:
            logger.info("AI overrode to APPROVED for transactionId=%s — no email sent",
                        transaction_id)


def _lookup_agent_and_transaction(transaction_id: str) -> tuple:
    """
    Resolves transactionId → (agent_email, tx_item) via two DynamoDB lookups.

    Returns the full transaction item so callers can include raw metrics
    (amount, country, date, type) without an extra round-trip.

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


def _fetch_transaction_history(client_id: str, exclude_transaction_id: str) -> list:
    """
    Fetches the client's recent transaction history from the ClientTimeIndex GSI,
    ordered newest-first, excluding the current transaction so it doesn't appear
    in both the 'current transaction' section and the history section of the prompt.
    """
    tx_table = _dynamodb.Table(_TRANSACTIONS_TABLE)
    result = tx_table.query(
        IndexName="ClientTimeIndex",
        KeyConditionExpression=Key("client_id").eq(client_id),
        ScanIndexForward=False,      # DESC — newest first
        Limit=_HISTORY_LIMIT + 1,   # fetch one extra to account for self-inclusion
    )
    items = result.get("Items", [])
    history = [t for t in items if t.get("transaction_id") != exclude_transaction_id]
    return history[:_HISTORY_LIMIT]


def _analyse_with_ai(data: dict, tx_item: dict, history: list) -> tuple:
    """
    Calls Bedrock to analyse whether the flagged transaction is genuinely fraudulent,
    given the rule-based signals and the client's full transaction history.

    Returns (decision, explanation) where decision is 'APPROVED' or 'PENDING_REVIEW'.
    Falls back to ('PENDING_REVIEW', raw_response) if the response cannot be parsed —
    this ensures the transaction stays flagged rather than being silently approved.
    """
    signals     = [s.strip() for s in data.get("signals", "").split(",") if s.strip()]
    signal_text = "; ".join(str(_SIGNAL_DESCRIPTIONS.get(s, s)) for s in signals) if signals else "none"
    tx_type_label = {"D": "Deposit", "W": "Withdrawal"}.get(tx_item.get("type", ""), tx_item.get("type", "N/A"))

    # Format transaction history as a readable list
    if history:
        history_lines = []
        for t in history:
            t_type = {"D": "Deposit", "W": "Withdrawal"}.get(t.get("type", ""), t.get("type", "?"))
            history_lines.append(
                f"  - {t.get('date', 'N/A')} | {t_type} | "
                f"Amount: {t.get('amount', 'N/A')} | "
                f"Country: {t.get('country', 'N/A')} | "
                f"Status: {t.get('status', 'N/A')}"
            )
        history_text = "\n".join(history_lines)
    else:
        history_text = "  No prior transaction history available."

    system_prompts = [
        {"text": (
            "You are an expert fraud analyst at a global bank, "
            "specialising in evaluating flagged transactions using both rule-based signals "
            "and full client transaction history to minimise false positives."
        )}
    ]

    user_message = {
        "role": "user",
        "content": [{"text": (
            f"CURRENT TRANSACTION (flagged by rule-based fraud system):\n"
            f"- Transaction ID : {data['transactionId']}\n"
            f"- Client ID      : {data['clientId']}\n"
            f"- Risk score     : {data.get('riskScore', 0)}/100\n"
            f"- Triggered signals: {signal_text}\n"
            f"- Amount         : {tx_item.get('amount', 'N/A')}\n"
            f"- Country        : {tx_item.get('country', 'N/A')}\n"
            f"- Date           : {tx_item.get('date', 'N/A')}\n"
            f"- Type           : {tx_type_label}\n\n"

            f"CLIENT'S RECENT TRANSACTION HISTORY (newest first, up to {_HISTORY_LIMIT} transactions):\n"
            f"{history_text}\n\n"

            f"TASK:\n"
            f"Using both the rule-based signals AND the client's full transaction history, decide:\n"
            f"- APPROVED      : The flagged behaviour is consistent with this client's normal pattern "
            f"(likely a false positive). No human review needed.\n"
            f"- PENDING_REVIEW: The flagged behaviour is genuinely anomalous for this client. "
            f"A human agent should review it.\n\n"

            f"GUIDELINES:\n"
            f"- Compare the current transaction's characteristics (amount, country, type) against "
            f"the client's historical pattern, not just against abstract thresholds.\n"
            f"- A GEO_SHIFT to a country that appears frequently in the client's history is less suspicious.\n"
            f"- A Z_SCORE spike is more suspicious if the client's history shows consistently small amounts.\n"
            f"- VELOCITY is more suspicious if the client rarely transacts multiple times in a short window.\n"
            f"- Do not add disclaimers, caveats, or recommended next steps.\n"
            f"- Keep the explanation in plain English, 2–3 short sentences, with no markdown.\n\n"

            f"FRAUD SIGNAL REFERENCE:\n"
            f"1. Z_SCORE   — transaction amount >3 standard deviations above client baseline\n"
            f"2. VELOCITY  — >5 transactions in the past hour\n"
            f"3. GEO_SHIFT — transaction country not seen in client's recent history\n\n"

            f"OUTPUT FORMAT (strictly follow — no extra text before or after):\n"
            f"DECISION: APPROVED|PENDING_REVIEW\n"
            f"EXPLANATION: <2-3 sentences citing actual values and history>"
        )}],
    }

    response = _bedrock.converse(
        modelId=_MODEL_ID,
        messages=[user_message],
        system=system_prompts,
        inferenceConfig={"maxTokens": 300, "temperature": 0.1},
    )
    raw = response["output"]["message"]["content"][0]["text"].strip()
    logger.info("Bedrock raw response for transactionId=%s: %s", data["transactionId"], raw)
    return _parse_ai_response(raw)


def _parse_ai_response(raw: str) -> tuple:
    """
    Parses the structured AI response into (decision, explanation).
    Falls back to ('PENDING_REVIEW', raw) if parsing fails — safe default.
    """
    decision    = "PENDING_REVIEW"  # safe default if parsing fails
    explanation = raw

    for line in raw.splitlines():
        line = line.strip()
        if line.startswith("DECISION:"):
            value = line.replace("DECISION:", "").strip()
            if value in ("APPROVED", "PENDING_REVIEW"):
                decision = value
        elif line.startswith("EXPLANATION:"):
            explanation = line.replace("EXPLANATION:", "").strip()

    return decision, explanation


def _store_ai_result(tx_item: dict, decision: str, explanation: str) -> None:
    """
    Writes the AI decision back onto the transaction item:
      - status                   → APPROVED or PENDING_REVIEW (overrides rule-based status)
      - aiExplanation            → the AI's plain-English reasoning
      - aiExplanationGeneratedAt → epoch ms timestamp
    """
    tx_table = _dynamodb.Table(_TRANSACTIONS_TABLE)
    tx_table.update_item(
        Key={
            "transaction_id": tx_item["transaction_id"],
            "timestamp":      tx_item["timestamp"],
        },
        UpdateExpression=(
            "SET #s = :status, "
            "aiExplanation = :exp, "
            "aiExplanationGeneratedAt = :ts"
        ),
        ExpressionAttributeNames={"#s": "status"},
        ExpressionAttributeValues={
            ":status": decision,
            ":exp":    explanation,
            ":ts":     int(time.time() * 1000),
        },
    )
    logger.info("Stored AI result transactionId=%s decision=%s",
                tx_item["transaction_id"], decision)


def _format_email(data: dict, explanation: str, agent_email: str, tx_item: dict) -> dict:
    tx_type_label = {"D": "Deposit", "W": "Withdrawal"}.get(tx_item.get("type", ""), tx_item.get("type", "N/A"))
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
            f"Status         : PENDING_REVIEW\n\n"
            f"--- FRAUD DETECTION ---\n"
            f"Risk Score     : {data['riskScore']}/100\n"
            f"Signals        : {data.get('signals', '')}\n\n"
            f"--- AI ANALYSIS ---\n"
            f"{explanation}\n\n"
            f"Scrooge Global Bank — Fraud Detection System"
        ),
    }
