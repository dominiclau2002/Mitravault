# Client Service Runbook

This runbook has two sections:
1. Local run and validation.
2. AWS deployment run and integration with real AWS services.

## 1) Local run and validation

## Prerequisites
- Java 17+
- Maven
- Docker Desktop
- `curl` or Postman

## Configure `.env` for local
Use local defaults in `.env`:

```dotenv
SPRING_PROFILES_ACTIVE=dev
DB_URL=jdbc:postgresql://localhost:5432/scrooge_bank
DB_USERNAME=postgres
DB_PASSWORD=<set-in-local-env>

COGNITO_ISSUER_URI=http://localhost:9999
COGNITO_JWKS_URI=http://localhost:9999/.well-known/jwks.json
COGNITO_JWKS_CACHE_TTL=300s

LOG_SQS_QUEUE_URL=http://localhost:4566/000000000000/logs
LOG_SQS_DLQ_QUEUE_URL=http://localhost:4566/000000000000/logs-dlq
SQS_ENDPOINT=http://localhost:4566
SQS_REGION=ap-southeast-1
REASSIGNMENT_SQS_QUEUE_URL=http://localhost:4566/000000000000/client-agent-reassignment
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

CACHE_TYPE=redis
REDIS_HOST=localhost
REDIS_PORT=6379
REDIS_USERNAME=
REDIS_PASSWORD=
REDIS_TIMEOUT=2000ms
REDIS_SSL=false
CLIENT_CACHE_TTL=300s

# Outbox publisher tuning
LOG_OUTBOX_BATCH_SIZE=200
LOG_OUTBOX_INTERVAL_MS=1000
LOG_OUTBOX_MAX_RETRIES=8
LOG_OUTBOX_BACKOFF_BASE_MS=500
LOG_OUTBOX_BACKOFF_MAX_MS=60000
LOG_OUTBOX_BACKOFF_JITTER_RATIO=0.2
```

## Start local dependencies and app
Run from `client/`:

```powershell
docker compose up --build
```

This starts local PostgreSQL, LocalStack (SQS), Cognito simulator, Redis, Adminer, and Client Service.

## Optional: run app locally (infra only in Docker)
From `client/`:

```powershell
docker compose up -d postgres adminer localstack cognito-simulator redis
mvn spring-boot:run "-Dspring-boot.run.profiles=dev"
```

## Validate health
- `GET http://localhost:8080/actuator/health`
- `GET http://localhost:8080/actuator/health/liveness`
- `GET http://localhost:8080/actuator/health/readiness`
- `GET http://localhost:8080/api/v1/monitoring/inbox` with bearer token (inbox dead-letter snapshot)

## Validate functional behavior
- Follow endpoint checks in `docs/TESTING.md`.
- Run tests:

```powershell
mvn test
```

## Validate reassignment inbox flow locally

1. Ensure queues exist (created automatically by LocalStack init scripts on container startup):

```powershell
docker compose exec localstack awslocal sqs list-queues
```

Expected to include:
- `client-agent-reassignment`
- `client-agent-reassignment-dlq`

2. Send a reassignment event:

```powershell
docker compose exec localstack awslocal sqs send-message `
  --queue-url http://localstack:4566/000000000000/client-agent-reassignment `
  --message-body "{\"eventId\":\"evt-manual-001\",\"disabledAgentId\":\"agent-1\",\"replacementAgentIds\":[\"agent-2\",\"agent-3\"],\"changedBy\":\"admin-1\",\"changeReason\":\"agent_disabled\"}"
```

3. Check client-service logs for processing:

```powershell
docker compose logs --since=5m client-service | findstr /I "Processed reassignment event Failed to process reassignment"
```

4. Verify queue depth:

```powershell
docker compose exec localstack awslocal sqs get-queue-attributes `
  --queue-url http://localstack:4566/000000000000/client-agent-reassignment `
  --attribute-names ApproximateNumberOfMessages ApproximateNumberOfMessagesNotVisible
```

Queue visibility tooling:
- LocalStack does not provide a RabbitMQ-style built-in dashboard for SQS queues.
- Use `awslocal` CLI commands (`list-queues`, `receive-message`, `get-queue-attributes`) for local inspection.
- In AWS, use the SQS Console and CloudWatch metrics for queue monitoring.

5. Verify inbox idempotency table:

```powershell
docker compose exec postgres psql -U postgres -d scrooge_bank -c "SELECT event_id, status, retry_count, next_attempt_at, processed_at, reassigned_count FROM client_reassignment_inbox ORDER BY COALESCE(processed_at, next_attempt_at) DESC LIMIT 20;"
```

6. Cleanup behavior and dead letters:
- Processed inbox rows (`status=PROCESSED`) are auto-deleted by a scheduled cleanup job.
- Default schedule is every 24 hours (`REASSIGNMENT_CLEANUP_INTERVAL_MS=86400000`).
- Default retention is 30 days (`REASSIGNMENT_PROCESSED_RETENTION_DAYS=30`).
- Dead letters (`status=DEAD_LETTER`) are not auto-deleted; keep them for investigation and optional replay.

7. Monitor dead-letter/backlog snapshot endpoint:

```powershell
$SERVICE_TOKEN = (Invoke-RestMethod -Method Post "http://localhost:9999/oauth2/token" `
  -Headers @{ Authorization = "Basic " + [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes("metrics-checker-local:metrics-checker-local-secret")) } `
  -ContentType "application/x-www-form-urlencoded" `
  -Body "grant_type=client_credentials&scope=monitoring.inbox.read").access_token
curl http://localhost:8080/api/v1/monitoring/inbox -H "Authorization: Bearer $SERVICE_TOKEN"
```

Expected JSON fields:
- `deadLetterCount`
- `oldestDeadLetterAgeMinutes`
- `failedDueCount`
- `observedAt`

## 2) AWS deployment and real service integration

## Architecture prerequisites
- App runtime (ECS)
- PostgreSQL (Amazon RDS)
  - RDS port `5432`
- Amazon Cognito User Pool
- Amazon SQS queue for Logs events
- AWS Lambda consumer (for SQS to DynamoDB logging flow)
- Amazon ElastiCache for Redis
  - ElastiCache Redis port `6379`
- CloudWatch logging and alarms

## Network and security prerequisites
- Place app, RDS, and ElastiCache in private subnets.
- Put ALB/API gateway in public subnet if internet-facing.
- Allow app security group to reach:


- SQS through IAM (no inbound SG rule needed)
- Enforce TLS at ingress and for Redis in transit.

## A) Integrate real Cognito

1. Create/identify Cognito User Pool.
2. Create App Client for the frontend or API caller.
3. Ensure tokens include:
- valid `iss` (pool issuer)
- group/role claims containing `AGENT` for client-domain API access
4. Set service env vars:
- `COGNITO_ISSUER_URI=https://cognito-idp.<region>.amazonaws.com/<user_pool_id>`
- `COGNITO_JWKS_URI=https://cognito-idp.<region>.amazonaws.com/<user_pool_id>/.well-known/jwks.json`
- `COGNITO_JWKS_CACHE_TTL=300s` (tune based on key-rotation policy and latency goals)
5. Where to find values:
- `COGNITO_ISSUER_URI`: AWS Console -> Cognito -> User pools -> your pool -> Overview -> Pool ARN / Token issuer (derive `https://cognito-idp.<region>.amazonaws.com/<user_pool_id>`).
- `COGNITO_JWKS_URI`: use `COGNITO_ISSUER_URI + "/.well-known/jwks.json"`.
- `COGNITO_JWKS_CACHE_TTL`: app tuning value; start with `300s`.

## B) Integrate real SQS

1. Create queues:
- Logs queue (example: `logs`) + Logs DLQ
- reassignment inbox queue (example: `client-agent-reassignment`) + reassignment DLQ
2. Configure redrive policies for both queue pairs.
3. Grant app IAM role permissions:
- `sqs:SendMessage`
- `sqs:ReceiveMessage`
- `sqs:DeleteMessage`
- `sqs:GetQueueAttributes`
- `sqs:GetQueueUrl`
4. Set service env vars:
- `LOG_SQS_QUEUE_URL=https://sqs.<region>.amazonaws.com/<account_id>/<queue_name>`
- `LOG_SQS_DLQ_QUEUE_URL=https://sqs.<region>.amazonaws.com/<account_id>/<dlq_name>`
- `REASSIGNMENT_SQS_QUEUE_URL=https://sqs.<region>.amazonaws.com/<account_id>/<reassignment_queue_name>`
- `REASSIGNMENT_INBOX_INTERVAL_MS`, `REASSIGNMENT_INBOX_MAX_MESSAGES`
- `REASSIGNMENT_PROCESSOR_BATCH_SIZE`, `REASSIGNMENT_PROCESSOR_INTERVAL_MS`
- `REASSIGNMENT_MAX_RETRIES`, `REASSIGNMENT_BACKOFF_BASE_MS`, `REASSIGNMENT_BACKOFF_MAX_MS`, `REASSIGNMENT_BACKOFF_JITTER_RATIO`
- `REASSIGNMENT_CLEANUP_INTERVAL_MS`, `REASSIGNMENT_PROCESSED_RETENTION_DAYS`
- `SQS_REGION=<region>`
- Leave `SQS_ENDPOINT` empty in AWS.
5. Optional publisher tuning:
- `LOG_OUTBOX_BATCH_SIZE` (default `200`)
- `LOG_OUTBOX_INTERVAL_MS` (default `1000`)
- `LOG_OUTBOX_MAX_RETRIES` (default `8`)
- `LOG_OUTBOX_BACKOFF_BASE_MS` (default `500`)
- `LOG_OUTBOX_BACKOFF_MAX_MS` (default `60000`)
- `LOG_OUTBOX_BACKOFF_JITTER_RATIO` (default `0.2`)
6. Where to find values:
- `LOG_SQS_QUEUE_URL`, `LOG_SQS_DLQ_QUEUE_URL`, `REASSIGNMENT_SQS_QUEUE_URL`: AWS Console -> SQS -> Queues -> select queue -> Details -> Queue URL.
- `SQS_REGION`: queue region in SQS console (top-right region selector) or from queue URL domain.
- `SQS_ENDPOINT`: leave empty in AWS. Set only for local emulators such as LocalStack.
- `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY` (if not using IAM role): AWS Console -> IAM -> Users -> Security credentials -> Create access key.
- `AWS_REGION`: same region as SQS/Cognito/RDS deployment region.

## C) Integrate real ElastiCache (Redis)

1. Create ElastiCache for Redis cluster/replication group.
2. Enable in-transit encryption and at-rest encryption.
3. Configure auth token and ACL user if your Redis setup uses them.
4. Allow app security group to connect to Redis endpoint on `6379`.
5. Set service env vars:
- `CACHE_TYPE=redis`
- `REDIS_HOST=<elasticache-primary-endpoint>`
- `REDIS_PORT=6379`
- `REDIS_SSL=true`
- `REDIS_USERNAME=<acl-username-if-used>`
- `REDIS_PASSWORD=<auth-token-or-password-if-used>`
- `REDIS_TIMEOUT=2000ms`
- `CLIENT_CACHE_TTL=300s` (tune as needed)
6. Where to find values:
- `REDIS_HOST`, `REDIS_PORT`: AWS Console -> ElastiCache -> Redis OSS -> your replication group -> Configuration endpoint / Primary endpoint and port.
- `REDIS_SSL`: set `true` when in-transit encryption is enabled (recommended).
- `REDIS_USERNAME`: AWS Console -> ElastiCache -> Users (if ACL/RBAC is enabled).
- `REDIS_PASSWORD`: auth token or user password from your secret source (typically AWS Secrets Manager), not from code/repo.
- `REDIS_TIMEOUT`, `CLIENT_CACHE_TTL`: app tuning values.
- No Redis/ElastiCache region env var is required by this service because it connects directly to Redis endpoint (`host:port`), not ElastiCache management APIs.

## D) Database and migration setup

Set DB env vars:
- `DB_URL=jdbc:postgresql://<rds-endpoint>:5432/<db_name>`
- `DB_USERNAME=<db_user>`
- `DB_PASSWORD=<db_password>`
Where to find values:
- `DB_URL` host and port: AWS Console -> RDS -> Databases -> your instance -> Connectivity & security -> Endpoint and port.
- `DB_USERNAME`: master username shown in RDS database configuration (or your app-specific DB user).
- `DB_PASSWORD`: from your secret source (Secrets Manager / Parameter Store), not from code/repo.

Flyway migrations run on startup. Ensure deployment role/user has required DDL/DML permissions.

## E) Runtime deployment checklist

- Deploy at least two service instances across AZs.
- Configure autoscaling based on CPU/memory and request rate.
- Use AWS Secrets Manager or SSM Parameter Store for secrets.
- Enable centralized logs and metrics in CloudWatch.
- Set alarms for:
- API 5xx spikes
- high p95/p99 latency
- SQS publish failures/retry growth
- Redis connection errors/timeouts

## F) Post-deploy verification

1. Health checks return UP on deployed endpoint.
2. JWT-protected API calls succeed with valid AGENT token.
3. Invalid/missing tokens are rejected (`401/403` behavior).
4. Logs events appear in SQS and are consumed by Lambda.
5. Cache-enabled reads show expected latency improvement and stable error rate.
6. Monitoring endpoint returns expected inbox snapshot:
   - `GET /api/v1/monitoring/inbox`
   - hook CloudWatch/Synthetic checks to alert on `deadLetterCount > 0` and stale `oldestDeadLetterAgeMinutes`.

## G) Metrics checker Lambda auth

Use the checker under `metrics-checker-lambda/` with handler `handler.lambda_handler`.
For local runs, copy `metrics-checker-lambda/.env.example` to `metrics-checker-lambda/.env`.

Required env vars:
- `COGNITO_TOKEN_URL=https://<your-cognito-domain>/oauth2/token`
- `COGNITO_CLIENT_ID=<machine-client-id>`
- `COGNITO_CLIENT_SECRET=<machine-client-secret>`
- `METRICS_ENDPOINTS=https://client.example.com/api/v1/monitoring/inbox`

Optional env vars:
- `COGNITO_SCOPE=<space-delimited-scope-list>`
- `HTTP_TIMEOUT_SECONDS=6`

Behavior:
- Lambda gets token using `client_credentials`.
- Lambda calls each metrics endpoint with `Authorization: Bearer <token>`.
- Lambda fails invocation on any non-2xx response to drive CloudWatch alarms.

## Operational guardrails
- Client-domain operations are AGENT ownership constrained.
- ADMIN role is not allowed for client CRUD/verify operations in this service.
- Keep Logs payloads free of sensitive plaintext fields.
- Disabled-agent reassignment is consumed via inbox queue and processed idempotently by `eventId`.

