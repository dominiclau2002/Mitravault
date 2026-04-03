# Logging Lambda

Centralised audit logging Lambda. Consumes log messages from the shared SQS `logging` queue and persists audit records to the DynamoDB Logs table.

## How it works

```
Your Service → SQS (logging queue) → Lambda → DynamoDB (itsa-testing-setup-dev-table-logs)
```

The Lambda is triggered automatically by SQS — you do not invoke it directly. Your service only needs to publish a message to the SQS queue.

## Local Docker Compose usage

In local development, SQS does not auto-trigger Lambda. The root `docker-compose.yml`
runs a `logging-worker` container that polls the `logs` SQS queue and calls
`handler.py` (`local_consumer.py`) to persist records into DynamoDB `logs`.

Start or refresh the local logging pipeline:

```bash
docker compose up -d logs-dynamodb-init logging-worker audit-query
```

Check queue depth and logs table count:

```bash
aws sqs get-queue-attributes \
  --queue-url http://localhost:4566/000000000000/logs \
  --attribute-names ApproximateNumberOfMessages \
  --endpoint-url http://localhost:4566 \
  --region ap-southeast-1

aws dynamodb scan \
  --table-name logs \
  --select COUNT \
  --endpoint-url http://localhost:8001 \
  --region ap-southeast-1
```

## DynamoDB Schema

| Attribute   | Type | Description                                      |
|-------------|------|--------------------------------------------------|
| `log_id`    | S (PK) | UUID for the log entry                         |
| `datetime`  | S (SK) | ISO 8601 event timestamp                       |
| `client_id` | S (GSI) | Client the action was performed on            |
| `crud_type` | S    | `CREATE`, `READ`, `UPDATE`, or `DELETE`          |
| `agent_id`  | S    | Cognito subject (`sub`) of the acting CRM user   |
| `changes`   | S    | JSON array of `{field, before, after}` objects   |
| `expires_at`| N    | Unix epoch TTL — 1 year from write (GDPR Art. 5) |

A GSI (`ClientIndex`) exists on `client_id + datetime` for querying logs by client.

## Message Format

Publish a JSON message to the SQS logging queue with the following structure:

```json
{
  "id": "550e8400-e29b-41d4-a716-446655440000",
  "crudType": "CREATE",
  "changes": [],
  "agentId": "cognito-sub-of-acting-user",
  "clientId": "42",
  "eventTimestamp": "2026-03-29T10:00:00Z"
}
```

### Field reference

| Field            | Required | Description                                                                 |
|------------------|----------|-----------------------------------------------------------------------------|
| `id`             | No       | UUID for the log entry. Auto-generated if omitted.                          |
| `crudType`       | Yes      | `CREATE`, `READ`, `UPDATE`, or `DELETE`                                     |
| `changes`        | Yes      | Array of field changes. Pass `[]` for CREATE/READ/DELETE.                   |
| `agentId`        | Yes      | Cognito `sub` claim of the user performing the action.                      |
| `clientId`       | Yes      | ID of the client being acted on. Can be a Long (e.g. `42`) or UUID string. |
| `eventTimestamp` | Yes      | ISO 8601 timestamp of when the action occurred.                             |

### Changes array (for UPDATE operations)

```json
{
  "crudType": "UPDATE",
  "changes": [
    { "field": "FIRST_NAME", "before": "J***", "after": "J***" },
    { "field": "EMAIL",      "before": "o***@e***.com", "after": "n***@e***.com" }
  ]
}
```

Important:
- Producers should publish masked values for sensitive fields.
- This Lambda also performs sink-side sanitization (field normalization + masking) before persisting `changes`.
- Malformed-record error logs include metadata only (for example `messageId` and error type), not raw payload bodies.

## How to publish from your service

### Java (AWS SDK v2)

```java
SqsClient sqsClient = SqsClient.builder().region(Region.AP_SOUTHEAST_1).build();

String body = String.format(
    "{\"id\":\"%s\",\"crudType\":\"%s\",\"changes\":[],\"agentId\":\"%s\",\"clientId\":\"%s\",\"eventTimestamp\":\"%s\"}",
    UUID.randomUUID(), "CREATE", agentId, clientId, Instant.now()
);

sqsClient.sendMessage(SendMessageRequest.builder()
    .queueUrl(System.getenv("LOG_SQS_QUEUE_URL"))
    .messageBody(body)
    .build());
```

### Python (boto3)

```python
import boto3, json, uuid
from datetime import datetime, timezone

sqs = boto3.client("sqs", region_name="ap-southeast-1")
sqs.send_message(
    QueueUrl=os.environ["LOG_SQS_QUEUE_URL"],
    MessageBody=json.dumps({
        "id": str(uuid.uuid4()),
        "crudType": "CREATE",
        "changes": [],
        "agentId": agent_id,
        "clientId": str(client_id),
        "eventTimestamp": datetime.now(timezone.utc).isoformat(),
    }),
)
```

## Environment variables

| Variable             | Description                          |
|----------------------|--------------------------------------|
| `DYNAMODB_TABLE_LOGS`| DynamoDB table name to write logs to |
| `DYNAMODB_ENDPOINT_URL` | Optional local DynamoDB endpoint (for docker-compose/local dev) |

## Running tests locally

```bash
cd logging-lambda
pip install -r requirements-dev.txt
pytest tests/ -v
```

Tests use `moto` to mock DynamoDB — no real AWS credentials required.
Masking behavior is also covered by `tests/test_masking.py` for parity with client-service masking semantics.

## Deployment

The Lambda is deployed automatically via GitHub Actions (`deploy-lambda.yml`) on every merge to `main`. It zips `handler.py` and runs `aws lambda update-function-code`.

To deploy manually:

```bash
cd logging-lambda
zip handler.zip handler.py
aws lambda update-function-code \
  --function-name itsa-testing-setup-dev-logging \
  --zip-file fileb://handler.zip \
  --region ap-southeast-1
```

## Error handling

- Malformed messages are skipped and logged — they do not block the rest of the batch
- There is no DLQ — log entries are best-effort (a missed log is acceptable)
- Each record in a batch is processed independently
