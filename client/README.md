# CRM Client Service

REST-based Spring Boot microservice for Scrooge Global Bank client profile management.

> **Contributing with AI?** See [guidelines for AI agents and contributors in ARCHITECTURE_DECISIONS.md](docs/ARCHITECTURE_DECISIONS.md#guidelines-for-ai-agents-and-contributors) before making changes.

## Features
- REST JSON API under `/api/v1/clients`
- OAuth2 resource server with JWT bearer authentication (Cognito-compatible claims)
- RBAC + ownership enforcement (`AGENT` only for client-domain operations)
- Agent disable orchestration support: User Service publishes reassignment events to SQS; Client Service consumes asynchronously
- Immutable logging pipeline: Client Service -> SQS -> Lambda -> DynamoDB
- Flyway migrations for client service relational schema

## API endpoints

| Method | Endpoint | Purpose |
|---|---|---|
| `POST` | `/api/v1/clients` | Create client (AGENT only) |
| `GET` | `/api/v1/clients/{clientId}` | Get one client (owner AGENT only) |
| `PATCH` | `/api/v1/clients/{clientId}` | Partial update (owner AGENT only) |
| `PUT` | `/api/v1/clients/{clientId}` | Full update semantics through same service validation |
| `PATCH` | `/api/v1/clients/{clientId}/verify` | Update verification status (`PENDING -> VERIFIED/REJECTED`) |
| `DELETE` | `/api/v1/clients/{clientId}` | Delete client (owner AGENT only) |

This table is a summary. For full request/response details and examples, see [docs/API.md](docs/API.md).

## Build and test
```bash
mvn clean test
```

For a step-by-step local verification flow (Docker, tokens, REST calls), see [docs/TESTING.md](docs/TESTING.md).

## Documentation

| Doc | Purpose |
|---|---|
| [docs/API.md](docs/API.md) | Full static endpoint documentation (no live docs required) |
| [docs/TESTING.md](docs/TESTING.md) | Local testing with REST endpoints |
| [src/test/README.md](src/test/README.md) | Unit and integration test catalog with test-by-test descriptions |
| [docs/PRD.md](docs/PRD.md) | Product requirements |
| [docs/ARCHITECTURE_DECISIONS.md](docs/ARCHITECTURE_DECISIONS.md) | Design decisions |
| [docs/RUNBOOK.md](docs/RUNBOOK.md) | Deployment and production operations |

## Postman

Postman assets are available in `client/postman/`.

Import both files into Postman:
- Collection: [postman/client-service.postman_collection.json](postman/client-service.postman_collection.json)
- Environment: [postman/client-service.local.postman_environment.json](postman/client-service.local.postman_environment.json)

## Local setup

All commands below are run from the `client/` directory.

Recommended full stack with Docker Compose (PostgreSQL, LocalStack, Cognito simulator, Adminer, app):

```bash
cd client
cp .env.example .env
docker compose up --build
```

Service URLs:
- API: `http://localhost:8080`
- Health: `http://localhost:8080/actuator/health`
- Cognito simulator: `http://localhost:9999`
- Adminer: `http://localhost:8081`

Alternative run mode (app local, infra in Docker):

```bash
cd client
docker compose up -d postgres adminer localstack cognito-simulator redis
cp .env.example .env
mvn spring-boot:run "-Dspring-boot.run.profiles=dev"
```

## Agent disable and reassignment

- Admins manage agent lifecycle in User Service, not in Client Service.
- When an agent is disabled, User Service publishes reassignment events to SQS.
- Client Service consumes events, reassigns affected clients, and records audit/history.
- Logs should capture admin initiation context and per-client ownership changes.

## Database tables

This section reflects Flyway migrations in `src/main/resources/db/migration`.

Implemented relational tables:
1. `client`
2. `log_outbox`
3. `client_agent_assignment_history`
4. `flyway_schema_history` (framework-managed)

### `client`

Purpose: primary client profile and ownership data.

| Column | Type | Nullable | Default | Notes |
|---|---|---|---|---|
| `client_id` | `BIGSERIAL` | No | auto | Primary key |
| `agent_id` | `VARCHAR(128)` | No | - | Owner identifier from User Service identity (`jwt.sub`) |
| `verification_status` | `VARCHAR(16)` | No | `'PENDING'` | Values map to enum `PENDING`, `VERIFIED`, `REJECTED` |
| `first_name` | `VARCHAR(120)` | No | - | Required |
| `last_name` | `VARCHAR(120)` | No | - | Required |
| `date_of_birth` | `DATE` | Yes | - | Service validates age rules |
| `gender` | `VARCHAR(32)` | Yes | - | Canonicalized by service |
| `email` | `VARCHAR(255)` | Yes | - | Unique |
| `phone` | `VARCHAR(50)` | Yes | - | Unique |
| `address` | `VARCHAR(255)` | Yes | - | - |
| `city` | `VARCHAR(120)` | Yes | - | - |
| `state` | `VARCHAR(120)` | Yes | - | - |
| `country` | `VARCHAR(120)` | Yes | - | Used in postal validation |
| `postal_code` | `VARCHAR(20)` | Yes | - | Service validation enforces country format and 4-10 length rule |

Constraints:
- PK: `client(client_id)`
- Unique: `uq_client_email` on `email`
- Unique: `uq_client_phone` on `phone`

Indexes:
- `idx_client_agent_id` on `agent_id`

### `log_outbox`

Purpose: transactional outbox for reliable audit publish to SQS.

| Column | Type | Nullable | Default | Notes |
|---|---|---|---|---|
| `id` | `BIGSERIAL` | No | auto | Primary key |
| `payload` | `TEXT` | No | - | Serialized audit event |
| `created_at` | `TIMESTAMPTZ` | No | `NOW()` | Event creation timestamp |
| `next_attempt_at` | `TIMESTAMPTZ` | No | `NOW()` | Next eligible publish time (supports backoff scheduling) |
| `retry_count` | `INT` | No | `0` | Publish retry counter |
| `last_error` | `TEXT` | Yes | - | Last publish failure detail |

Constraints:
- PK: `log_outbox(id)`

Indexes:
- `idx_log_outbox_created` on `created_at`
- `idx_log_outbox_next_attempt` on (`next_attempt_at`, `created_at`)

### `client_agent_assignment_history`

Purpose: ownership timeline of each client across agent reassignments.

| Column | Type | Nullable | Default | Notes |
|---|---|---|---|---|
| `id` | `BIGSERIAL` | No | auto | Primary key |
| `client_id` | `BIGINT` | No | - | FK to local `client(client_id)` |
| `agent_id` | `VARCHAR(128)` | No | - | External User Service agent identifier (no cross-service FK) |
| `start_at` | `TIMESTAMPTZ` | No | `NOW()` | Assignment start |
| `end_at` | `TIMESTAMPTZ` | Yes | `NULL` | `NULL` means active assignment |
| `change_reason` | `VARCHAR(64)` | No | - | Reason such as `agent_disabled`, `manual_transfer` |
| `changed_by` | `VARCHAR(255)` | No | - | Initiating actor (`admin`, `system`, `user-service`) |
| `note` | `TEXT` | Yes | - | Optional notes |
| `source_event_id` | `VARCHAR(128)` | No | - | Idempotency key for event-driven changes |

Constraints:
- PK: `client_agent_assignment_history(id)`
- FK: `client_id -> client(client_id)`
- Partial unique index: one open assignment per client (`end_at IS NULL`)

Indexes:
- `uq_assignment_history_open_client` (partial unique on `client_id` where `end_at IS NULL`)
- `idx_assignment_history_client_start` on (`client_id`, `start_at DESC`)
- `idx_assignment_history_source_event` on `source_event_id`

### `flyway_schema_history`

Purpose: migration metadata table maintained by Flyway.

Notes:
- Do not modify manually.
- Tracks applied migration version, checksum, installer, and success state.

## Audit storage

- Client Service publishes audit events to SQS.
- Lambda logging service consumes those events and writes to DynamoDB.
- Client Service does not write directly to DynamoDB.
- Reliability details (transactional outbox, retries, jitter, DLQ): see [docs/OUTBOX_PATTERN.md](docs/OUTBOX_PATTERN.md).

## Outbox Pattern and SQS retry strategy

The service uses the transactional outbox pattern so client data changes and audit-event creation are committed atomically in Postgres, then published asynchronously to SQS.

Flow:
1. A client-domain operation commits business data and inserts an audit payload into `log_outbox` in the same DB transaction.
2. A scheduled publisher polls due outbox rows and sends them to SQS using `SendMessageBatch`.
3. Successful publishes delete outbox rows.
4. Failed publishes increment retry state and schedule a future attempt with exponential backoff plus jitter.
5. When retry limit is reached, publisher attempts DLQ forwarding; on successful DLQ publish, the outbox row is removed.

### Row locking strategy:
- Polling query uses `FOR UPDATE SKIP LOCKED` and `next_attempt_at <= NOW()`.
- This allows multiple service instances to publish concurrently without double-processing the same outbox rows in the same cycle.

### Retry, exponential backoff, and jitter

- Retries are tracked per outbox row (`retry_count`), and each failure sets `next_attempt_at` using exponential backoff with jitter. 
- Backoff grows as `backoff_base_ms * 2^(retry_count-1)` up to `backoff_max_ms`, and jitter adds a random +/- range (`delay * backoff_jitter_ratio`) to avoid synchronized retry spikes. 
- When retries hit `max_retries`, the message is sent through the DLQ path.

## Production deployment

Set production values for:
- `COGNITO_ISSUER_URI`, `COGNITO_AUDIENCE`, `COGNITO_JWKS_URI`, `COGNITO_JWKS_CACHE_TTL`
- `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`
- `LOG_SQS_QUEUE_URL`, `LOG_SQS_DLQ_QUEUE_URL`, `LOG_SQS_ENDPOINT`, `LOG_SQS_ACCESS_KEY`, `LOG_SQS_SECRET_KEY`
- Cache (ElastiCache Redis): `CACHE_TYPE=redis`, `REDIS_HOST`, `REDIS_PORT`, `REDIS_USERNAME`, `REDIS_PASSWORD`, `REDIS_SSL=true`, `CLIENT_CACHE_TTL`

Use AWS-native secret management for all credentials and connection secrets.

## Things left to do

Items tracked from codebase TODOs and known gaps:

- Logs
  - [ ] Make audit log messages more descriptive while still hiding PII, look into techniques to hide PII like hashing
  - [ ] Log even when update makes no change (any time there is an interaction with an endpoint need to log)
- SQS
  - [x] Use SQS batch send for outbox publisher
  - [x] Add max retries, exponential backoff + jitter, and DLQ handling
  - [x] Add row locking strategy for outbox polling across multiple instances
- [x] Add caching
- Cognito
  - [x] Add JWKS caching for production
  - [ ] Re-validate real Cognito token claim shape (`aud` vs `client_id`) during AWS integration and update validator/tests (especially `CognitoJwtValidatorTest`) if assumptions are incorrect
- Security
  - [x] Add CI/CD pipeline (build/test/deploy)
  - [x] Expand security test coverage
- Reassigning clients feature
  - [ ] subscribe to MQ for a message from user service to reassign the clients for a certain agent
- Docs
  - [ ] add in MQ stuff into docs
  - [ ] determine if runbook and testing md files should be changed to be more concise / focused. They seem a little weird
  - [ ] modify the section on AI help, put the exact rule I use
  - [ ] ask about how the verification status is being updated
