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
DB_PASSWORD=postgres

COGNITO_ISSUER_URI=http://localhost:9999
COGNITO_JWKS_URI=http://localhost:9999/.well-known/jwks.json
COGNITO_AUDIENCE=client-service
COGNITO_JWKS_CACHE_TTL=300s

LOG_SQS_QUEUE_URL=http://localhost:4566/000000000000/client-audit-log
LOG_SQS_DLQ_QUEUE_URL=http://localhost:4566/000000000000/client-audit-log-dlq
LOG_SQS_ENDPOINT=http://localhost:4566
LOG_SQS_REGION=ap-southeast-1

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

## Validate functional behavior
- Follow endpoint checks in `docs/TESTING.md`.
- Run tests:

```powershell
mvn test
```

## 2) AWS deployment and real service integration

## Architecture prerequisites
- App runtime (ECS)
- PostgreSQL (Amaxon RDS)
  - RDS port `5432`
- Amazon Cognito User Pool
- Amazon SQS queue for audit events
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
- valid audience/client id value expected by this service
- group/role claims containing `AGENT` for client-domain API access
4. Set service env vars:
- `COGNITO_ISSUER_URI=https://cognito-idp.<region>.amazonaws.com/<user_pool_id>`
- `COGNITO_JWKS_URI=https://cognito-idp.<region>.amazonaws.com/<user_pool_id>/.well-known/jwks.json`
- `COGNITO_AUDIENCE=<expected-client-id-or-audience>`
- `COGNITO_JWKS_CACHE_TTL=300s` (tune based on key-rotation policy and latency goals)

## B) Integrate real SQS

1. Create queue for audit events (example: `client-audit-log`).
2. Create DLQ and redrive policy.
3. Grant app IAM role permissions:
- `sqs:SendMessage`
- `sqs:GetQueueAttributes`
- `sqs:GetQueueUrl`
4. Set service env vars:
- `LOG_SQS_QUEUE_URL=https://sqs.<region>.amazonaws.com/<account_id>/<queue_name>`
- `LOG_SQS_DLQ_QUEUE_URL=https://sqs.<region>.amazonaws.com/<account_id>/<dlq_name>`
- `LOG_SQS_REGION=<region>`
- Leave `LOG_SQS_ENDPOINT` empty in AWS.
5. Optional publisher tuning:
- `LOG_OUTBOX_BATCH_SIZE` (default `200`)
- `LOG_OUTBOX_INTERVAL_MS` (default `1000`)
- `LOG_OUTBOX_MAX_RETRIES` (default `8`)
- `LOG_OUTBOX_BACKOFF_BASE_MS` (default `500`)
- `LOG_OUTBOX_BACKOFF_MAX_MS` (default `60000`)
- `LOG_OUTBOX_BACKOFF_JITTER_RATIO` (default `0.2`)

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

## D) Database and migration setup

Set DB env vars:
- `DB_URL=jdbc:postgresql://<rds-endpoint>:5432/<db_name>`
- `DB_USERNAME=<db_user>`
- `DB_PASSWORD=<db_password>`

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
4. Audit events appear in SQS and are consumed by Lambda.
5. Cache-enabled reads show expected latency improvement and stable error rate.

## Operational guardrails
- Client-domain operations are AGENT ownership constrained.
- ADMIN role is not allowed for client CRUD/verify operations in this service.
- Keep audit payloads free of sensitive plaintext fields.
