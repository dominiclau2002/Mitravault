# CRM Client Service

SOAP-based Spring Boot microservice for Scrooge Global Bank client profile management.

> **Contributing with AI?** See [guidelines for AI agents and contributors in ARCHITECTURE_DECISIONS.md](ARCHITECTURE_DECISIONS.md#guidelines-for-ai-agents-and-contributors) before making changes.

## Features
- Contract-first SOAP endpoint (`/ws`) with XSD-based WSDL generation.
- JWT validation from SOAP `Authorization` header (Cognito-compatible claims).
- WS-Security interceptor chain (timestamp + signature with optional encryption policy).
- RBAC + ownership enforcement (`ADMIN` and `AGENT`); only agents can create clients; every client must have a non-null agent.
- Immutable logging via SQS: service sends messages to SQS, Lambda writes to DynamoDB.
- Flyway migrations for client profile relational schema only.

## Build and test
```bash
mvn clean test
```

For a step-by-step guide to test the service locally (SOAP requests, RBAC, Postman, Cognito simulator), see [TESTING.md](TESTING.md). The guide was tested with the **dev profile** (WS-Security disabled). For testing with WS-Security enabled, see [Testing with WS-Security](TESTING.md#testing-with-ws-security).

## Documentation

| Doc | Purpose |
|-----|---------|
| [TESTING.md](TESTING.md) | Local testing, Postman, WS-Security |
| [PRD.md](PRD.md) | Product requirements |
| [ARCHITECTURE_DECISIONS.md](ARCHITECTURE_DECISIONS.md) | Design decisions |
| [RUNBOOK.md](RUNBOOK.md) | Deployment, keystore, production |

## Local setup

All commands below are run from the `client/` directory.

**Recommended: full stack with Docker Compose** (PostgreSQL, LocalStack, Cognito, Adminer, and the app):

```bash
cd client
cp .env.example .env   # create .env if needed
docker compose --profile app up --build
```

Service URLs: app `http://localhost:8080`, WSDL `http://localhost:8080/ws/clientService.wsdl`, Cognito `http://localhost:9999`, Adminer `http://localhost:8081`.

For step-by-step testing (Postman, tokens, SOAP requests), see [TESTING.md](TESTING.md).

**Alternative: run the app locally** against Docker infra (Postgres, LocalStack, Cognito):

```bash
docker compose up -d
cp .env.example .env
mvn spring-boot:run "-Dspring-boot.run.profiles=dev"
```

## Cognito variables (production)

Once AWS Cognito is configured, set these in `.env`:

| Variable | Where to find it |
|----------|------------------|
| `COGNITO_ISSUER_URI` | Cognito console → User pools → your pool → **User pool ID**. Format: `https://cognito-idp.<region>.amazonaws.com/<user-pool-id>` |
| `COGNITO_AUDIENCE` | Cognito console → User pools → your pool → **App integration** → App clients → **Client id** |
| `COGNITO_JWKS_URI` | Same base as issuer + `/.well-known/jwks.json`. Example: `https://cognito-idp.us-east-1.amazonaws.com/us-east-1_ABC123xyz/.well-known/jwks.json` |

**Steps:**
1. In AWS Console, open **Amazon Cognito** → **User pools** → select your pool.
2. Copy the **User pool ID** (e.g. `us-east-1_ABC123xyz`) and your **region** (e.g. `us-east-1`).
3. Build `COGNITO_ISSUER_URI`: `https://cognito-idp.<region>.amazonaws.com/<user-pool-id>`
4. Build `COGNITO_JWKS_URI`: `<COGNITO_ISSUER_URI>/.well-known/jwks.json`
5. In **App integration** → **App clients**, create or select an app client; copy the **Client id** → `COGNITO_AUDIENCE`

Ensure the app client has `cognito:groups` in the ID token (configure in **Attribute verification and user account confirmation** / token claims) so roles (e.g. `AGENT`, `ADMIN`) are available for RBAC.

## Production deployment

In production, the WS-Security keystore and truststore should be sourced from **AWS Secrets Manager** (or similar secrets store), not local files. For production, configure:

- `WS_KEYSTORE_PATH`, `WS_TRUSTSTORE_PATH` — paths or references to secrets (e.g. Secrets Manager ARN or mount point)
- `WS_KEYSTORE_PASSWORD`, `WS_PRIVATE_KEY_PASSWORD`, `WS_TRUSTSTORE_PASSWORD` — injected from Secrets Manager
- `COGNITO_*` — production Cognito pool values
- `DB_*` — production database connection details
- `LOG_SQS_*` — production SQS queue and credentials

See RUNBOOK.md for keystore/truststore generation and configuration details.

## Things left to do

Items gathered from codebase TODOs and planned improvements:

**Audit logging**
- [ ] Make audit log messages more descriptive while hiding PII
- [ ] Skip logging when no fields changed (compare before/after to avoid noise)
- [ ] Enforce row locking in log outbox when fetching (multiple instances may publish same rows)
- [ ] Switch to SQS batch send for outbox publishing
- [ ] Add max retry limit, exponential backoff + jitter, and dead-letter queue for failed SQS publishes

**WS-Security**
- [ ] Allow flexible security (encryption only for PII, not entire payload) for performance
- [ ] Review if `BearerTokenResolver` for `/ws` is still required

**Verification status**
- [ ] Clarify auth for `UpdateVerificationStatus` (Lambda vs service role; request actor handling)

**Performance**
- [ ] Add JWKS caching for production (currently no-op cache; consider TTL cache to reduce JWKS fetches)
- [ ] Add general caching with ElastiCache (Redis/Memcached) for frequently accessed data

**CI/CD**
- [ ] Add CI/CD pipeline (build, test, deploy)

**Security**
- [ ] Add more comprehensive security tests
