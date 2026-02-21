# Client Service Runbook

## Production checklist
- Configure HTTPS termination at ingress/load balancer.
- Provide PostgreSQL connection settings and verify connection pooling.
- Provide SQS queue and IAM permissions for log message publishing; Lambda logging service consumes and writes to DynamoDB.
- Set Cognito issuer, audience, and JWKS URI.
- Provision WS-Security keystore/truststore via **AWS Secrets Manager**; set env variables to reference secrets (see WS-Security section).
- Enable log aggregation and monitor log event throughput.

## Health and readiness
- Liveness: `GET /actuator/health/liveness`
- Readiness: `GET /actuator/health/readiness`
- General health: `GET /actuator/health`

## Deployment notes
- Service is stateless and can be horizontally scaled behind a load balancer.
- Rollouts should use at least two instances across separate AZs.
- Flyway migrations run on startup for relational client schema and log outbox.
- Logs: Client Service writes to `log_outbox` (same transaction as business op) → OutboxPublisher drains to SQS → Lambda consumes → Lambda writes to DynamoDB.

## Audit logging (outbox pattern)
- Every client action is persisted to `log_outbox` in the same DB transaction. Logs are never dropped.
- A scheduled publisher polls the outbox and sends events to SQS. On SQS failure, records are retried (retry_count, last_error updated).
- Without `LOG_SQS_QUEUE_URL`, events remain in outbox; publisher is disabled. Configure SQS to drain.

## Dev setup for logging
- Ensure SQS queue exists (LocalStack: `docker run --rm -p 4566:4566 localstack/localstack`).
- Set:
  - `LOG_SQS_QUEUE_URL` — queue URL for log messages
  - `LOG_SQS_ENDPOINT=http://localhost:4566` (for LocalStack)
  - `LOG_SQS_ACCESS_KEY`, `LOG_SQS_SECRET_KEY` (local credentials)
- Optional: `LOG_OUTBOX_BATCH_SIZE` (default 50), `LOG_OUTBOX_INTERVAL_MS` (default 5000).
- Lambda logging service must be deployed to consume from SQS and write to DynamoDB.

## WS-Security keystore and truststore

WS-Security uses SHA-256, AES-256, and RSA-OAEP. Keys should be RSA 4096 for production.

**Production:** In production, the keystore and truststore (and their passwords) must be sourced from **AWS Secrets Manager** or equivalent. Generate the keystore/truststore locally (below), upload to Secrets Manager, then configure `WS_KEYSTORE_PATH`, `WS_TRUSTSTORE_PATH`, and password env variables to reference those secrets. For local dev, use file paths and `.env`; change all WS-Security env variables for production.

### Generate keystore (server private key + cert)

```bash
keytool -genkeypair -alias client-service -keyalg RSA -keysize 4096 -sigalg SHA256withRSA -validity 3650 -storetype PKCS12 -keystore keystore.p12 -storepass password -dname "CN=client-service"
```

If using a different password, replace `password` with your keystore password.

Export the server cert for clients to obtain `client-service-cert.cer`:

```bash
keytool -exportcert -alias client-service -keystore keystore.p12 -storetype PKCS12 -storepass password -file client-service-cert.cer
```

If using a different password, replace `password` with your keystore password.

### Generate truststore (client certs)

Import each trusted client certificate into the truststore. Replace `client-public.cer` with the certificate file from each client you trust:

```bash
keytool -importcert -alias client-public -file client-public.cer -keystore truststore.p12 -storetype PKCS12 -storepass password -noprompt
```

If using a different password, replace `password` with your truststore password.

### Configuration

Set in environment or `application.yml`. **For production:** these values must reference AWS Secrets Manager (or equivalent); change all env variables from local file paths to secret references.

| Variable | Description |
|----------|-------------|
| `WS_KEYSTORE_PATH` | Path to keystore (local) or reference to secret (production) |
| `WS_KEYSTORE_PASSWORD` | Keystore password — inject from Secrets Manager in production |
| `WS_PRIVATE_KEY_PASSWORD` | Private key password (defaults to keystore password) |
| `WS_KEY_ALIAS` | Alias for signing/decryption (default: `client-service`) |
| `WS_TRUSTSTORE_PATH` | Path to truststore (local) or reference to secret (production) |
| `WS_TRUSTSTORE_PASSWORD` | Truststore password — inject from Secrets Manager in production |

To run without Signature/Encrypt (e.g. local dev), set `inbound-signature-required: false` and `require-encryption: false` in `client-service.security.ws-security`.

## Business rules
- Only agents can create clients; admins cannot.
- Every client must have a non-null `agent_id` (corresponding agent).

## Security operations
- Rotate Cognito app client secrets and keys per policy.
- Rotate WS-Security key material on a fixed schedule.
- Block requests missing valid JWT or invalid WS-Security headers.
- Lambda logging service keeps logs immutable in DynamoDB; do not expose sensitive data in before/after values.
