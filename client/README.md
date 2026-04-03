# CRM Client Service

REST-based Spring Boot microservice for Scrooge Global Bank client profile management.

## What this service does

- Manages client profiles (`/api/v1/clients`)
- Enforces JWT-based role and ownership controls
- Processes disabled-agent reassignment events from SQS inbox
- Publishes audit log events via transactional outbox to SQS
- Enqueues client lifecycle emails via transactional outbox
- Exposes inbox monitoring metrics
- Supports GDPR workflows:
  - Article 17 delete (async enqueue): `DELETE /api/v1/clients/{clientId}/gdpr`
  - Article 17 status: `GET /api/v1/clients/{clientId}/gdpr/{erasureRequestId}`
  - Article 20 export: `GET /api/v1/clients/{clientId}/export`

## Access model (current implementation)

- `AGENT`:
  - create client
  - list/get own clients
  - patch/put/delete own clients
  - verify own clients
  - GDPR delete/export own clients
- `ADMIN`:
  - list all clients
  - get any client
  - call admin monitoring endpoint: `POST /api/v1/monitoring/test-email`
  - cannot mutate client records
- Any authenticated token:
  - `GET /api/v1/monitoring/inbox`

## API endpoints (summary)

| Method | Endpoint | Purpose |
|---|---|---|
| `POST` | `/api/v1/clients` | Create client (AGENT only) |
| `GET` | `/api/v1/clients` | List clients (AGENT own only, ADMIN all) |
| `GET` | `/api/v1/clients/{clientId}` | Get client (AGENT owner-scoped, ADMIN any) |
| `PATCH` | `/api/v1/clients/{clientId}` | Partial update (AGENT owner-only) |
| `PUT` | `/api/v1/clients/{clientId}` | Same service path as PATCH (partial merge) |
| `PATCH` | `/api/v1/clients/{clientId}/verify` | Verification state transition |
| `DELETE` | `/api/v1/clients/{clientId}` | Delete client (AGENT owner-only) |
| `DELETE` | `/api/v1/clients/{clientId}/gdpr` | GDPR Article 17 erasure job enqueue (`202 Accepted`) |
| `GET` | `/api/v1/clients/{clientId}/gdpr/{erasureRequestId}` | GDPR erasure job status |
| `GET` | `/api/v1/clients/{clientId}/export` | GDPR Article 20 ZIP export |
| `GET` | `/api/v1/monitoring/inbox` | Reassignment + GDPR dead-letter metrics |
| `POST` | `/api/v1/monitoring/test-email` | Admin test email enqueue |

Verification lifecycle:
- Create default: `NOT_VERIFIED`
- Allowed transitions:
  - `NOT_VERIFIED -> PENDING`
  - `PENDING -> VERIFIED`
  - `PENDING -> REJECTED`

## Local run

From `client/`:

```bash
docker compose up --build
```

Alternative (app local, infra in Docker):

```bash
docker compose up -d postgres adminer localstack cognito-simulator redis
mvn spring-boot:run "-Dspring-boot.run.profiles=dev"
```

## Build and test

```bash
mvn clean test
```

## Database tables

Flyway-managed local schema includes:
- `client`
- `log_outbox`
- `email_outbox`
- `client_agent_assignment_history`
- `client_reassignment_inbox`
- `gdpr_erasure_job`
- `flyway_schema_history`

## Documentation

| Doc | Purpose |
|---|---|
| [docs/API.md](docs/API.md) | Full endpoint contract and queue schemas |
| [docs/RUNBOOK.md](docs/RUNBOOK.md) | Local run + AWS operational runbook |
| [docs/TESTING.md](docs/TESTING.md) | Endpoint test scenarios and expected responses |
| [docs/PRD.md](docs/PRD.md) | Product requirements aligned to implementation |
| [docs/ARCHITECTURE_DECISIONS.md](docs/ARCHITECTURE_DECISIONS.md) | Active architecture decisions and superseded notes |
| [src/test/README.md](src/test/README.md) | Test inventory and purpose |

## Postman assets

Located in `client/postman/`:
- `client-service.prod.postman_collection.json`
- `client-service.monitoring.postman_collection.json`
- `client-service.local.postman_environment.json`
- `client-service.prod.postman_environment.json`
- `POSTMAN_USAGE.md`
