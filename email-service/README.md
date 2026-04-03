# email-service

Lightweight email notification worker for local development.

In production this code is intended to run as an AWS Lambda triggered by SQS.
For local testing, this folder provides a Dockerized worker that polls SQS and
invokes the same `src.handler.handler` function used by Lambda.

## What it does

- Polls the email queue (`EMAIL_QUEUE_URL`) from LocalStack SQS
- Converts SQS messages into Lambda-style event records
- Calls `src.handler.handler(event, None)`
- Sends email using SES API (pointed at LocalStack via `SES_ENDPOINT`)
- Logs processing metadata (`messageId`, error type) without logging raw email payload bodies

## Prerequisites

- `client` stack running (provides LocalStack + queues)
- `user-service` stack running (publishes reassignment events)
- Docker Desktop running

## Run locally

1. Start the `client` stack first (provides LocalStack SQS/SES):

```bash
cd client
docker-compose up -d
```

2. Start the email worker:

```bash
cd email-service
docker compose up --build
```

### Real SES mode (recommended for inbox delivery tests)

By default, this worker can read messages from LocalStack SQS and send via real AWS SES.
Before starting, export:

```bash
export AWS_ACCESS_KEY_ID=<your-aws-access-key-id>
export AWS_SECRET_ACCESS_KEY=<your-aws-secret-access-key>
export AWS_SESSION_TOKEN=<optional-session-token>
export AWS_REGION=ap-southeast-1
export SES_REGION=ap-southeast-1
export EMAIL_FROM=<verified-sender-or-domain-address>
```

Notes:

- `EMAIL_FROM` must be verified in SES (or be from a verified domain).
- Keep `SQS_ENDPOINT` and `EMAIL_QUEUE_URL` pointing to LocalStack when testing client-service locally.
- Do not set `SES_ENDPOINT` when using real AWS SES.

3. Watch logs for processing and send events:

```bash
docker logs -f scrooge-email-worker
```

## Running the tests

Tests run locally on your machine — no Docker stack needed. All AWS calls are mocked.

### First-time setup

```bash
# From email-service/
make install
```

This creates a venv at `path/to/venv/` and installs all dev dependencies.

### Run tests

```bash
make test
```

### What the tests cover

| File                              | What it tests                                                          |
| --------------------------------- | ---------------------------------------------------------------------- |
| `tests/unit/test_email_sender.py` | SES send logic, batch processing, error handling per record            |
| `tests/unit/test_sqs_worker.py`   | SQS poll loop, SES sender verification, queue creation, error recovery |

## Important env vars

- `EMAIL_QUEUE_URL`: SQS queue URL consumed by the worker
- `SQS_ENDPOINT`: LocalStack endpoint for SQS
- `SES_ENDPOINT`: LocalStack endpoint for SES
- `EMAIL_FROM`: sender address used for SES send_email
- `SQS_REGION` and `SES_REGION`: AWS regions for each client

## Production note

For AWS Lambda deployment, package `src/` and configure:

- Lambda trigger: SQS queue with email messages
- Environment: `EMAIL_FROM`, `SES_REGION` (no `SES_ENDPOINT` in AWS)
- IAM permissions: `ses:SendEmail`
