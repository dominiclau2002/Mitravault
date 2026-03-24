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

## Prerequisites

- `client` stack running (provides LocalStack + queues)
- `user-service` stack running (publishes reassignment events)
- Docker Desktop running

## Run locally

1. Start the worker:

```bash
cd email-service
docker compose up --build
```

2. Keep it running while you test disable/reassignment flows in the web UI.

3. Watch logs for processing and send events:

```bash
docker logs -f scrooge-email-worker
```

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
