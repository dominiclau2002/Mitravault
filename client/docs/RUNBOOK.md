# Client Service Runbook

## Production checklist
- Configure HTTPS termination at ingress/load balancer.
- Provide PostgreSQL connection settings and verify connection pooling.
- Provide SQS queue and IAM permissions for audit event publishing.
- Ensure Lambda logging service is deployed to consume SQS and write to DynamoDB.
- Set Cognito `issuer`, `audience`, and `jwks-uri`.
- Enable centralized log aggregation and alerting.

## Health and readiness
- Liveness: `GET /actuator/health/liveness`
- Readiness: `GET /actuator/health/readiness`
- General health: `GET /actuator/health`

## Deployment notes
- Service is stateless and can be horizontally scaled.
- Run at least two instances across separate AZs.
- Flyway migrations run on startup.
- Audit flow: DB transaction writes business data + outbox record -> publisher sends to SQS -> Lambda writes to DynamoDB.

## Audit logging (outbox pattern)
- Every state-changing operation writes to `log_outbox` in the same DB transaction.
- A scheduled publisher sends queued messages to SQS.
- On publish failures, `retry_count` and `last_error` are updated for retry handling.
- If `LOG_SQS_QUEUE_URL` is missing, publisher is disabled and events remain in outbox.

## Dev setup for logging
- Ensure queue exists in LocalStack.
- Configure:
- `LOG_SQS_QUEUE_URL`
- `LOG_SQS_ENDPOINT=http://localhost:4566`
- `LOG_SQS_ACCESS_KEY`
- `LOG_SQS_SECRET_KEY`
- Optional tuning:
- `LOG_OUTBOX_BATCH_SIZE` (default 50)
- `LOG_OUTBOX_INTERVAL_MS` (default 5000)

## Security operations
- Rotate Cognito app client credentials and signing keys per policy.
- Enforce JWT validation on all `/api/v1/**` endpoints.
- Monitor 401/403 rates and unusual token issuer/audience failures.
- Keep audit payloads free of sensitive plaintext data.

## Business rules (operational guardrails)
- Client-domain operations are AGENT ownership constrained.
- Human ADMIN users are not permitted to call client-domain CRUD/verify APIs.
- Disabled-agent reassignment is triggered asynchronously by User Service via SQS.
