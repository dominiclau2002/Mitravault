# Client Service Runbook

This runbook is split into:
1. Local run and validation
2. AWS deployment and integration

## 1) Local run and validation

## Prerequisites
- Java 17+
- Maven
- Docker Desktop
- `curl` or Postman

## Local environment variables

Use `client/.env` for docker-compose local runs.

Minimum useful local values:

```dotenv
SPRING_PROFILES_ACTIVE=dev

# Postgres container bootstrap password
DB_PASS=postgres

# App DB connection
DB_URL=jdbc:postgresql://localhost:5432/scrooge_bank
DB_USERNAME=postgres
DB_PASSWORD=postgres

# Cognito simulator
COGNITO_ISSUER_URI=http://localhost:9999
COGNITO_JWKS_URI=http://localhost:9999/.well-known/jwks.json
COGNITO_JWKS_CACHE_TTL=300s

# SQS (LocalStack)
SQS_REGION=ap-southeast-1
SQS_ENDPOINT=http://localhost:4566
LOG_SQS_QUEUE_URL=http://localhost:4566/000000000000/logs
LOG_SQS_DLQ_QUEUE_URL=http://localhost:4566/000000000000/logs-dlq
REASSIGNMENT_SQS_QUEUE_URL=http://localhost:4566/000000000000/client-agent-reassignment
EMAIL_SQS_QUEUE_URL=http://localhost:4566/000000000000/email-notifications

# Reassignment inbox tuning
REASSIGNMENT_INBOX_INTERVAL_MS=1000
REASSIGNMENT_INBOX_MAX_MESSAGES=10
REASSIGNMENT_PROCESSOR_BATCH_SIZE=100
REASSIGNMENT_PROCESSOR_INTERVAL_MS=1000
REASSIGNMENT_MAX_RETRIES=8
REASSIGNMENT_BACKOFF_BASE_MS=500
REASSIGNMENT_BACKOFF_MAX_MS=60000
REASSIGNMENT_BACKOFF_JITTER_RATIO=0.2
REASSIGNMENT_CLEANUP_INTERVAL_MS=86400000
REASSIGNMENT_PROCESSED_RETENTION_DAYS=30

# Log outbox tuning
LOG_OUTBOX_BATCH_SIZE=200
LOG_OUTBOX_INTERVAL_MS=1000
LOG_OUTBOX_MAX_RETRIES=8
LOG_OUTBOX_BACKOFF_BASE_MS=500
LOG_OUTBOX_BACKOFF_MAX_MS=60000
LOG_OUTBOX_BACKOFF_JITTER_RATIO=0.2

# Email outbox tuning
EMAIL_OUTBOX_BATCH_SIZE=200
EMAIL_OUTBOX_INTERVAL_MS=1000
EMAIL_OUTBOX_MAX_RETRIES=8
EMAIL_OUTBOX_BACKOFF_BASE_MS=500
EMAIL_OUTBOX_BACKOFF_MAX_MS=60000
EMAIL_OUTBOX_BACKOFF_JITTER_RATIO=0.2
EMAIL_FROM_ADDRESS=noreply@scroogebank.com

# GDPR erasure orchestration tuning
GDPR_ERASURE_BATCH_SIZE=100
GDPR_ERASURE_INTERVAL_MS=1000
GDPR_ERASURE_MAX_RETRIES=8
GDPR_ERASURE_BACKOFF_BASE_MS=500
GDPR_ERASURE_BACKOFF_MAX_MS=60000
GDPR_ERASURE_BACKOFF_JITTER_RATIO=0.2

# Redis cache
CACHE_TYPE=redis
REDIS_HOST=localhost
REDIS_PORT=6379
REDIS_USERNAME=
REDIS_PASSWORD=
REDIS_TIMEOUT=2000ms
REDIS_SSL=false
CLIENT_CACHE_TTL=300s

# GDPR downstream endpoints
ACCOUNT_SERVICE_URL=http://localhost:8082
TRANSACTION_SERVICE_URL=http://localhost:7001
AUDIT_SERVICE_URL=http://localhost:9000
```

## Start local dependencies and app

From `client/`:

```powershell
docker compose up --build
```

This starts:
- Postgres
- LocalStack (SQS + SES)
- Redis
- Cognito simulator
- Adminer
- client-service

## Optional run mode: app local, infra in Docker

From `client/`:

```powershell
docker compose up -d postgres adminer localstack cognito-simulator redis
mvn spring-boot:run "-Dspring-boot.run.profiles=dev"
```

## Validate health and basic metadata

- `GET http://localhost:8080/actuator/health`
- `GET http://localhost:8080/actuator/health/liveness`
- `GET http://localhost:8080/actuator/health/readiness`
- `GET http://localhost:8080/actuator/info`

## Validate authentication and API behavior

- Follow endpoint scenarios in `docs/TESTING.md`.
- Run automated tests:

```powershell
mvn test
```

## Validate LocalStack queues

Queue init scripts currently ensure these queues:
- `logs`
- `logs-dlq`
- `client-agent-reassignment`
- `client-agent-reassignment-dlq`
- `email-notifications`
- `email-notifications-dlq`

Check:

```powershell
docker compose exec localstack awslocal sqs list-queues
```

## Validate reassignment inbox flow locally

1. Send a reassignment event:

```powershell
docker compose exec localstack awslocal sqs send-message `
  --queue-url http://localstack:4566/000000000000/client-agent-reassignment `
  --message-body "{\"eventId\":\"evt-manual-001\",\"disabledAgentId\":\"agent-1\",\"replacementAgentIds\":[\"agent-2\",\"agent-3\"],\"changedBy\":\"admin-1\",\"changeReason\":\"agent_disabled\"}"
```

2. Check service logs:

```powershell
docker compose logs --since=5m client-service | findstr /I "Processed reassignment event failed"
```

3. Verify inbox table state:

```powershell
docker compose exec postgres psql -U postgres -d scrooge_bank -c "SELECT event_id, status, retry_count, next_attempt_at, processed_at, reassigned_count FROM client_reassignment_inbox ORDER BY COALESCE(processed_at, next_attempt_at) DESC LIMIT 20;"
```

4. Confirm metrics endpoint:

```powershell
$SERVICE_TOKEN = (Invoke-RestMethod -Method Post "http://localhost:9999/oauth2/token" `
  -Headers @{ Authorization = "Basic " + [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes("metrics-checker-local:metrics-checker-local-secret")) } `
  -ContentType "application/x-www-form-urlencoded" `
  -Body "grant_type=client_credentials&scope=monitoring.inbox.read").access_token
curl http://localhost:8080/api/v1/monitoring/inbox -H "Authorization: Bearer $SERVICE_TOKEN"
```

Expected fields:
- `reassignmentDeadLetterCount`
- `gdprDeadLetterCount`
- `totalDeadLetterCount`
- `oldestReassignmentDeadLetterAgeMinutes`
- `reassignmentFailedDueCount`
- `observedAt`

Optional DB visibility for GDPR erasure jobs:

```powershell
docker compose exec postgres psql -U postgres -d scrooge_bank -c "SELECT erasure_request_id, client_id, status, accounts_status, transactions_status, audit_logs_status, client_status, attempt_count, dead_lettered, next_attempt_at, updated_at FROM gdpr_erasure_job ORDER BY updated_at DESC LIMIT 20;"
```

## Validate email pipeline locally

1. Enqueue an email via admin endpoint (admin token required):

```bash
curl -X POST "http://localhost:8080/api/v1/monitoring/test-email" \
  -H "Authorization: Bearer <admin-token>"
```

2. Check `email_outbox` rows and service logs:

```powershell
docker compose exec postgres psql -U postgres -d scrooge_bank -c "SELECT id, recipient, retry_count, dead_lettered, next_attempt_at FROM email_outbox ORDER BY id DESC LIMIT 20;"
docker compose logs --since=5m client-service | findstr /I "Email"
```

## 2) AWS deployment and real integration

## Infrastructure prerequisites
- Runtime (ECS/EKS/EC2)
- PostgreSQL (RDS)
- Cognito user pool and app clients
- SQS queues:
  - logs + logs DLQ
  - client-agent-reassignment + reassignment DLQ
  - email-notifications + email-notifications DLQ
- Redis (ElastiCache)
- CloudWatch logs/alarms

## Network/security prerequisites
- Place runtime, RDS, and Redis in private subnets
- Terminate TLS at ALB/API gateway
- Grant IAM permissions for SQS and (if used) DynamoDB GDPR cleanup access

## A) Cognito integration

Set:
- `COGNITO_ISSUER_URI=https://cognito-idp.<region>.amazonaws.com/<user_pool_id>`
- `COGNITO_JWKS_URI=https://cognito-idp.<region>.amazonaws.com/<user_pool_id>/.well-known/jwks.json`
- `COGNITO_JWKS_CACHE_TTL=300s`

## B) SQS integration

Set:
- `LOG_SQS_QUEUE_URL`
- `LOG_SQS_DLQ_QUEUE_URL`
- `REASSIGNMENT_SQS_QUEUE_URL`
- `EMAIL_SQS_QUEUE_URL`
- `SQS_REGION`
- leave `SQS_ENDPOINT` empty in AWS

Publisher/processor tuning envs may be set per workload:
- `LOG_OUTBOX_*`
- `EMAIL_OUTBOX_*`
- `REASSIGNMENT_*`

## C) Redis integration

Set:
- `CACHE_TYPE=redis`
- `REDIS_HOST`
- `REDIS_PORT=6379`
- `REDIS_SSL=true` (recommended)
- optional `REDIS_USERNAME` / `REDIS_PASSWORD`
- `CLIENT_CACHE_TTL`

## D) Database and migrations

Set:
- `DB_URL=jdbc:postgresql://<rds-endpoint>:5432/<db_name>`
- `DB_USERNAME`
- `DB_PASSWORD`

Flyway runs on startup; deployment DB user must have required DDL/DML permissions.

## E) GDPR integration settings

Set:
- `ACCOUNT_SERVICE_URL`
- `TRANSACTION_SERVICE_URL`
- `AUDIT_SERVICE_URL` (audit-query endpoint exposing `DELETE /api/v1/logs/client/{clientId}`)

## F) Post-deploy verification checklist

1. Health/readiness endpoints are `UP`.
2. AGENT token can create and mutate owned client records.
3. ADMIN token can list/get clients and call `/api/v1/monitoring/test-email`.
4. `/api/v1/monitoring/inbox` returns valid metrics with service token.
5. Log outbox publishes to logs queue and handles retries correctly.
6. Email outbox delivers and tracks retries/dead-lettered rows.
7. Reassignment inbox and GDPR erasure jobs surface dead letters in metrics.

## G) Metrics checker Lambda authentication

Use machine credentials (`client_credentials`) to fetch token and call:
- `GET /api/v1/monitoring/inbox`

Recommended alarms:
- non-2xx from metrics endpoint
- sustained `totalDeadLetterCount > 0`
- increasing `reassignmentFailedDueCount`
