# CRM Client Service

REST-based Spring Boot microservice for Scrooge Global Bank client profile management.

> **Contributing with AI?** See [guidelines for AI agents and contributors in ARCHITECTURE_DECISIONS.md](docs/ARCHITECTURE_DECISIONS.md#guidelines-for-ai-agents-and-contributors) before making changes.
>
> **Project AI agent rules (add yours here and in `.codex/rules/AGENTS.md`):**
> - Always verify implementation against `docs/PRD.md`, `docs/ARCHITECTURE_DECISIONS.md`, and relevant documentation files (for example `docs/API.md`, `docs/RUNBOOK.md`, `docs/TESTING.md`, `src/test/README.md`); flag conflicts before proceeding.
> - After coding, re-check alignment with `docs/PRD.md`, `docs/ARCHITECTURE_DECISIONS.md`, and relevant documentation files.
> - When user-supplied requirements change behavior, update relevant docs accordingly.
> - Whenever code is changed, update documentation in the same change, either as inline comments in the changed code file(s) or in relevant markdown documentation files.
> - When tests change, always update `client/src/test/README.md` in the same change (including meaningful test renames/add/remove/behavior changes).
> - In each class, include a short class-responsibility comment near the top (below imports).
> - For non-trivial functions, add a short purpose comment.

## Features
- REST JSON API under `/api/v1/clients`
- OAuth2 resource server with JWT bearer authentication (Cognito-compatible claims)
- RBAC + ownership enforcement (`AGENT` only for client-domain operations)
- Agent disable orchestration support: User Service publishes reassignment events to SQS; Client Service consumes asynchronously
- Client lifecycle email notifications via transactional email outbox with pluggable transport (SMTP adapter today; easy swap to external email service)
- Inbox monitoring endpoint: authenticated `GET /api/v1/monitoring/inbox` for dead-letter/backlog snapshot
- Immutable logging pipeline: Client Service -> SQS -> Lambda -> DynamoDB
- Flyway migrations for client service relational schema

## API endpoints

| Method | Endpoint | Purpose |
|---|---|---|
| `POST` | `/api/v1/clients` | Create client (AGENT only) |
| `GET` | `/api/v1/clients` | List all clients owned by authenticated AGENT |
| `GET` | `/api/v1/clients/{clientId}` | Get one client (owner AGENT only) |
| `PATCH` | `/api/v1/clients/{clientId}` | Partial update (owner AGENT only) |
| `PUT` | `/api/v1/clients/{clientId}` | Full update semantics through same service validation |
| `PATCH` | `/api/v1/clients/{clientId}/verify` | Update verification status (`PENDING -> VERIFIED/REJECTED`) |
| `DELETE` | `/api/v1/clients/{clientId}` | Delete client (owner AGENT only) |

This table is a summary. For full request/response details and examples, see [docs/API.md](docs/API.md).

## Email notifications

Emails are sent asynchronously via `email_outbox` after the business transaction commits successfully.

Email trigger points:
- `POST /api/v1/clients` -> welcome email to client.
- `PATCH/PUT /api/v1/clients/{clientId}` -> profile updated email to client (only when at least one field changed).
- `PATCH /api/v1/clients/{clientId}/verify` -> verification status update email to client.
- `DELETE /api/v1/clients/{clientId}` -> profile removed email to client.
- Disabled-agent reassignment event processing:
  - per reassigned client -> reassignment email to client.
  - per receiving agent -> summary email with assigned client count.

<details>
<summary>Example email content by trigger</summary>

Create client (welcome)
```text
Subject: Welcome to Scrooge Global Bank
Dear Jane,

Your client profile has been created successfully.
Current verification status: PENDING.

Regards,
Scrooge Global Bank
```

Update client profile
```text
Subject: Your Client Profile Was Updated
Dear Janet,

Your client profile details were updated in our CRM records.
If you did not request this update, please contact support.

Regards,
Scrooge Global Bank
```

Update verification status
```text
Subject: Your Verification Status Has Been Updated
Dear Jane,

Your verification status is now: VERIFIED.
If you have questions, please contact support.

Regards,
Scrooge Global Bank
```

Delete client profile
```text
Subject: Your Client Profile Was Removed
Dear Jane,

Your client profile has been removed from our CRM system.
If this was unexpected, please contact support.

Regards,
Scrooge Global Bank
```

Reassignment notice to client
```text
Subject: Your CRM Agent Has Been Updated
Dear Jane,

We would like to inform you that your assigned CRM agent has been updated as part of an internal account change.

Your client services will continue without interruption. If you have any questions, please contact us.

Regards,
Scrooge Global Bank
```

Reassignment summary to receiving agent
```text
Subject: New Clients Assigned to You
Hello,

You have been assigned 3 new clients as part of an internal account change.

Please log in to the CRM to view your updated client list.

Regards,
Scrooge Global Bank
```

</details>

## Build and test
```bash
mvn clean test
```

### Testing email notifications locally

**Prerequisites:** docker compose must be running (`docker compose up` from `client/`).

Insert a row directly into the email outbox — the scheduler picks it up within ~1 second:
```bash
docker exec scrooge-postgres psql -U postgres -d scrooge_bank -c \
  "INSERT INTO email_outbox (client_id, recipient, subject, body, retry_count, dead_lettered, created_at, next_attempt_at) \
   VALUES (1, 'test@example.com', 'Test Subject', 'Test Body', 0, false, NOW(), NOW());"
```

Then check the client service logs for confirmation:
```bash
docker logs scrooge-client-service --tail 5
# Look for: Email notification queued for test@example.com
```

**Automated integration test** (also requires docker compose running):
```bash
cd client
mvn test -Dtest=EmailNotificationPublisherLocalStackIntegrationTest
```

This test calls `EmailNotificationPublisher.publish()` directly against LocalStack SQS and asserts the message lands in the queue with the correct JSON payload. If LocalStack is not running, the test is skipped (not failed).

For documentation split:
- [docs/RUNBOOK.md](docs/RUNBOOK.md): environment bootstrap, local runtime operations, AWS deployment/integration, and monitoring checks.
- [docs/TESTING.md](docs/TESTING.md): endpoint-by-endpoint validation scenarios, request examples, and expected outcomes.

## Documentation

| Doc | Purpose |
|---|---|
| [docs/API.md](docs/API.md) | Full static endpoint and message queue schema documentation  |
| [docs/RUNBOOK.md](docs/RUNBOOK.md) | Local setup/bootstrap, operational run procedures, AWS deployment/integration, and monitoring/alert checks |
| [docs/TESTING.md](docs/TESTING.md) | Test execution guide only: API test scenarios, sample requests, and expected responses (uses RUNBOOK for setup) |
| [src/test/README.md](src/test/README.md) | Unit and integration test catalog with test-by-test descriptions |
| [docs/PRD.md](docs/PRD.md) | Product requirements |
| [docs/ARCHITECTURE_DECISIONS.md](docs/ARCHITECTURE_DECISIONS.md) | Design decisions |

## Postman

Postman assets are available in `client/postman/`.

Import both files into Postman:
- Collection: [postman/client-service.postman_collection.json](postman/client-service.postman_collection.json)
- Monitoring Collection: [postman/client-service.monitoring.postman_collection.json](postman/client-service.monitoring.postman_collection.json)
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
- Client Service consumes events, reassigns affected clients, and records Logs/history.
- Logs should capture admin initiation context and per-client ownership changes.
- Operational snapshot endpoint: authenticated `GET /api/v1/monitoring/inbox` returns `deadLetterCount`, `oldestDeadLetterAgeMinutes`, `failedDueCount`, and `observedAt`.

## Database tables

This section reflects Flyway migrations in `src/main/resources/db/migration`.

Implemented relational tables:
1. `client`
2. `log_outbox`
3. `email_outbox`
4. `client_agent_assignment_history`
5. `client_reassignment_inbox`
6. `flyway_schema_history` (framework-managed)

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
- Unique: `uq_client_email_ci` on `LOWER(email)` (case-insensitive uniqueness)
- Unique: `uq_client_phone` on `phone`

Indexes:
- `idx_client_agent_id_client_id` on (`agent_id`, `client_id`)

### `log_outbox`

Purpose: transactional outbox for reliable Logs publish to SQS.

| Column | Type | Nullable | Default | Notes |
|---|---|---|---|---|
| `id` | `BIGSERIAL` | No | auto | Primary key |
| `payload` | `TEXT` | No | - | Serialized Logs event |
| `created_at` | `TIMESTAMPTZ` | No | `NOW()` | Event creation timestamp |
| `next_attempt_at` | `TIMESTAMPTZ` | No | `NOW()` | Next eligible publish time (supports backoff scheduling) |
| `retry_count` | `INT` | No | `0` | Publish retry counter |
| `last_error` | `TEXT` | Yes | - | Last publish failure detail |

Constraints:
- PK: `log_outbox(id)`

Indexes:
- `idx_log_outbox_created` on `created_at`
- `idx_log_outbox_next_attempt` on (`next_attempt_at`, `created_at`)

### `email_outbox`

Purpose: transactional outbox for reliable asynchronous email delivery.

| Column | Type | Nullable | Default | Notes |
|---|---|---|---|---|
| `id` | `BIGSERIAL` | No | auto | Primary key |
| `client_id` | `BIGINT` | Yes | - | Related client id when applicable (nullable for agent summary notifications) |
| `recipient` | `VARCHAR(255)` | No | - | Email recipient |
| `subject` | `VARCHAR(255)` | No | - | Email subject |
| `body` | `TEXT` | No | - | Email body content |
| `created_at` | `TIMESTAMPTZ` | No | `NOW()` | Outbox record creation time |
| `retry_count` | `INT` | No | `0` | Delivery retry counter |
| `last_error` | `VARCHAR(4096)` | Yes | - | Last delivery failure detail |
| `next_attempt_at` | `TIMESTAMPTZ` | No | `NOW()` | Next eligible delivery time |
| `dead_lettered` | `BOOLEAN` | No | `FALSE` | Marked true when max retries are exhausted |

Constraints:
- PK: `email_outbox(id)`

Indexes:
- `idx_email_outbox_pending` on (`dead_lettered`, `next_attempt_at`, `created_at`)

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

### `client_reassignment_inbox`

Purpose: idempotent inbox record for consumed disabled-agent reassignment events.

| Column | Type | Nullable | Default | Notes |
|---|---|---|---|---|
| `event_id` | `VARCHAR(128)` | No | - | Primary key; message idempotency key |
| `message_body` | `TEXT` | No | - | Original consumed SQS message body |
| `processed_at` | `TIMESTAMPTZ` | Yes | `NULL` | Set when processing completes (success or dead-letter) |
| `reassigned_count` | `INT` | No | `0` | Number of clients moved for the event |
| `status` | `VARCHAR(16)` | No | `PENDING` | `PENDING`, `FAILED`, `PROCESSED`, `DEAD_LETTER` |
| `retry_count` | `INT` | No | `0` | Business processing retry attempts |
| `next_attempt_at` | `TIMESTAMPTZ` | No | `NOW()` | Next eligible business retry time |
| `last_error` | `TEXT` | Yes | - | Last processing failure detail |

## Inbox Pattern (Reassignment)

- User Service publishes disabled-agent events to reassignment SQS queue.
- Client Service poller ingests messages into `client_reassignment_inbox` and acknowledges SQS.
- Duplicate events (`eventId` already in inbox) are treated as no-op and acknowledged.
- Separate inbox processor scans due rows from DB and executes reassignment logic.
- Business failures are retried from DB with backoff+jitter.
- Retry exhaustion marks inbox rows as `DEAD_LETTER`.
- Processed rows are auto-cleaned on a schedule (default daily) after retention (default 30 days).
- Dead-letter rows are retained for investigation/replay and are not auto-cleaned by default.
- Invalid business payloads are not auto-corrected by Client Service (for example `disabledAgentId` included in `replacementAgentIds`).
- Producer callback note: SQS has no direct consumer callback to User Service, and Client Service currently does not publish explicit success/failure notifications back to User Service.

## Logs storage

- Client Service publishes Logs events to SQS.
- Lambda logging service consumes those events and writes to DynamoDB.
- Client Service does not write directly to DynamoDB.
- Reliability details (transactional outbox, retries, jitter, DLQ): see [docs/OUTBOX_PATTERN.md](docs/OUTBOX_PATTERN.md).

## Outbox Pattern and SQS retry strategy

The service uses the transactional outbox pattern so client data changes and Logs-event creation are committed atomically in Postgres, then published asynchronously to SQS.

Flow:
1. A client-domain operation commits business data and inserts a Logs payload into `log_outbox` in the same DB transaction.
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
- `COGNITO_ISSUER_URI`, `COGNITO_JWKS_URI`, `COGNITO_JWKS_CACHE_TTL`
- `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`
- `LOG_SQS_QUEUE_URL`, `LOG_SQS_DLQ_QUEUE_URL`, `SQS_ENDPOINT`, `SQS_REGION`, `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`
- `REASSIGNMENT_SQS_QUEUE_URL`, `REASSIGNMENT_INBOX_INTERVAL_MS`, `REASSIGNMENT_INBOX_MAX_MESSAGES`
- `REASSIGNMENT_PROCESSOR_BATCH_SIZE`, `REASSIGNMENT_PROCESSOR_INTERVAL_MS`, `REASSIGNMENT_MAX_RETRIES`
- `REASSIGNMENT_BACKOFF_BASE_MS`, `REASSIGNMENT_BACKOFF_MAX_MS`, `REASSIGNMENT_BACKOFF_JITTER_RATIO`
- `REASSIGNMENT_CLEANUP_INTERVAL_MS`, `REASSIGNMENT_PROCESSED_RETENTION_DAYS`
- `EMAIL_OUTBOX_BATCH_SIZE`, `EMAIL_OUTBOX_INTERVAL_MS`, `EMAIL_OUTBOX_MAX_RETRIES`
- `EMAIL_OUTBOX_BACKOFF_BASE_MS`, `EMAIL_OUTBOX_BACKOFF_MAX_MS`, `EMAIL_OUTBOX_BACKOFF_JITTER_RATIO`
- `EMAIL_FROM_ADDRESS`
- Cache (ElastiCache Redis): `CACHE_TYPE=redis`, `REDIS_HOST`, `REDIS_PORT`, `REDIS_USERNAME`, `REDIS_PASSWORD`, `REDIS_SSL=true`, `CLIENT_CACHE_TTL`

Use AWS-native secret management for all credentials and connection secrets.

## Metrics Checker Lambda

- Reference implementation: `metrics-checker-lambda/handler.py`
- Purpose: obtain Cognito service token (`client_credentials`) and call metrics endpoint(s) with bearer auth.

## Things left to do

Items tracked from codebase TODOs and known gaps:
  - [ ] Figure out why get 1 client so slow. Isit indexing wrong?
  - [ ] use burpsuite to force a 403 on browser to see if the removal of error pages worked properly
  - [ ] look into pipeline optimisation / remove redundant building
  - [ ] monitor index usage and prune unused indexes periodically
    <details>
    <summary>Implementation steps</summary>

    1. Reset statistics at the start of an observation window:
       - `SELECT pg_stat_reset();`
    2. Run representative workload (normal traffic + batch jobs) for a fixed period.
    3. Inspect index usage and size:
       - Query `pg_stat_user_indexes` ordered by `idx_scan ASC`.
    4. Identify candidates:
       - zero-scan, non-PK, non-unique indexes after a representative window.
    5. Validate before removal:
       - check `EXPLAIN ANALYZE` for affected queries.
    6. Drop only confirmed-unused indexes, one change at a time, then re-measure.

    </details>
  - [x] implement lambda to check on all the DLQs across the different services
    - [x] each service to expose a metrics endpoint for the monitoring
