# CRM Client Service Product Requirements Document (PRD)

## 1. Overview

Client Service is a Spring Boot REST microservice that manages client profiles and ownership-scoped operations.

Implemented scope:
- Client profile create/read/update/delete
- Verification status lifecycle management
- Agent ownership enforcement
- Disabled-agent reassignment processing via SQS inbox pattern
- Audit log event publishing via transactional outbox to SQS
- Client lifecycle email notifications via transactional outbox
- GDPR support endpoints (Article 17 delete, Article 20 export)
- OAuth2 JWT authentication (Cognito-compatible)

## 2. Architecture and Boundaries

### 2.1 Service boundary

Client Service owns its relational schema and does not directly access external service databases.

Local tables:
- `client`
- `log_outbox`
- `email_outbox`
- `client_agent_assignment_history`
- `client_reassignment_inbox`
- `gdpr_erasure_job`

External interactions are API- or queue-based:
- User Service -> reassignment SQS events
- Account/Transaction services -> GDPR workflows
- Logging/Email downstream workers via SQS

### 2.2 Communication

- REST over HTTPS/JSON (`/api/v1/**`)
- SQS for asynchronous integrations

### 2.3 Security model

- JWT bearer authentication for protected endpoints
- Issuer and JWKS validation
- Role + ownership checks in service logic

## 3. Security Requirements

### 3.1 JWT requirements

Protected requests must provide:
- valid bearer token
- valid issuer/signature/expiry

For endpoints that resolve user actor context:
- `sub` required
- `cognito:groups` required with supported role values (`AGENT`, `ADMIN`, `ROOT_ADMIN` alias)

### 3.2 Role model and authorization

Roles:
- `AGENT`
- `ADMIN`

Authorization matrix:
- `AGENT`:
  - create client
  - list/get own clients
  - update/delete own clients
  - update verification on own clients
  - GDPR delete/export on own clients
- `ADMIN`:
  - list all clients
  - get any client by id
  - monitoring test-email endpoint
  - cannot mutate client records

Monitoring endpoint:
- `GET /api/v1/monitoring/inbox` requires authenticated JWT, role-agnostic

### 3.3 Ownership enforcement

Ownership key:
- `client.agent_id = jwt.sub`

Behavior:
- AGENT non-owner reads/updates/deletes return `404` (non-disclosure style)

## 4. Functional Requirements

### 4.1 Client onboarding workflow

Create flow:
1. Validate request fields.
2. Normalize canonical values.
3. Resolve `agent_id` from JWT subject.
4. Persist client record.
5. Set `verification_status = NOT_VERIFIED`.
6. Write `CREATE` audit log to outbox.
7. Enqueue welcome email to email outbox.
8. Return generated `clientId`.

### 4.2 Verification status workflow

States:
- `NOT_VERIFIED`
- `PENDING`
- `VERIFIED`
- `REJECTED`

Allowed transitions:
- `NOT_VERIFIED -> PENDING`
- `PENDING -> VERIFIED`
- `PENDING -> REJECTED`

Any other transition is rejected.

### 4.3 Client management operations

Implemented endpoints:
- `POST /api/v1/clients`
- `GET /api/v1/clients`
- `GET /api/v1/clients/{clientId}`
- `PATCH /api/v1/clients/{clientId}`
- `PUT /api/v1/clients/{clientId}` (same partial-merge semantics as PATCH)
- `PATCH /api/v1/clients/{clientId}/verify`
- `DELETE /api/v1/clients/{clientId}`
- `DELETE /api/v1/clients/{clientId}/gdpr`
- `GET /api/v1/clients/{clientId}/gdpr/{erasureRequestId}`
- `GET /api/v1/clients/{clientId}/export`

### 4.4 Disabled-agent reassignment workflow

Flow:
1. User Service publishes disabled-agent event to reassignment queue.
2. Poller ingests message into `client_reassignment_inbox`.
3. Processor executes reassignment from DB inbox rows.
4. Service redistributes clients using least-loaded strategy.
5. Assignment history is updated.
6. Per-client reassignment logs are emitted.
7. Client and agent notification emails are enqueued.

Event requirements:
- `eventId` required, non-blank
- `disabledAgentId` required, non-blank
- `replacementAgentIds` required and must contain at least one non-blank target
- replacement list must not include disabled agent id

Idempotency key:
- `eventId`

Retry/dead-letter:
- poller leaves malformed ingest payloads on SQS for redrive
- processor retries business failures from DB and marks exhausted rows `DEAD_LETTER`

### 4.5 GDPR workflows

Article 17 endpoint (`DELETE /api/v1/clients/{id}/gdpr`):
- enqueues an asynchronous erasure job (`202 Accepted`) and returns `erasureRequestId`
- erasure processor executes account delete, transaction delete, audit-log delete via audit-query API, and local row delete steps
- failed jobs are retried with backoff/jitter and transition to `DEAD_LETTER` after retry exhaustion

Article 17 status endpoint (`GET /api/v1/clients/{id}/gdpr/{erasureRequestId}`):
- returns current erasure job status and per-step completion/failure state

Article 20 endpoint (`GET /clients/{id}/export`):
- returns ZIP containing:
  - `profile.json`
  - `accounts.json`
  - `transactions.csv`

### 4.6 Validation and normalization rules

Field-level validation:
- names: letters/spaces, length 2-50
- DOB: past date, age 18-100
- gender: canonical set (`Male`, `Female`, `Non-binary`, `prefer not to say`)
- email: format + unique (case-insensitive)
- phone: digits after normalization, country-code and country-length match, unique
- address: length 5-100
- postal: country-specific format

Supported country rule set:
- `SG`, `MY`, `ID`, `TH`, `PH`, `VN`, `IN`, `AU`, `US`, `CA`, `GB`

Normalization:
- trim strings
- lowercase email
- phone strips non-digits
- canonicalize gender labels

## 5. Data Model Requirements

### 5.1 Client

Key fields:
- `client_id` (PK)
- `agent_id` (required)
- `verification_status` default `NOT_VERIFIED`
- profile fields (name, dob, gender, contact, address)

Indexes/constraints:
- unique case-insensitive email index (`LOWER(email)`)
- unique phone
- `(agent_id, client_id)` index for ownership-scoped access

### 5.2 Assignment history

`client_agent_assignment_history` tracks ownership timeline with:
- `client_id`, `agent_id`, `start_at`, `end_at`
- `change_reason`, `changed_by`, `source_event_id`

One open row per client (`end_at IS NULL`).

### 5.3 Reassignment inbox

`client_reassignment_inbox` tracks ingestion and processor lifecycle:
- `status` in `PENDING|FAILED|PROCESSED|DEAD_LETTER`
- `retry_count`, `next_attempt_at`, `last_error`, `processed_at`, `reassigned_count`

### 5.4 Log outbox

`log_outbox` stores serialized `LogMessage` payloads with retry scheduling and optional DLQ forwarding by publisher.

### 5.5 Email outbox

`email_outbox` stores delivery intents with retry scheduling and `dead_lettered` marker on exhaustion.

### 5.6 GDPR erasure jobs

`gdpr_erasure_job` tracks asynchronous Article 17 orchestration:
- `status` in `PENDING|IN_PROGRESS|FAILED|DEAD_LETTER|COMPLETED`
- per-step statuses: `accounts_status`, `transactions_status`, `audit_logs_status`, `client_status`
- retry metadata: `attempt_count`, `next_attempt_at`, `last_error`, `dead_lettered`

## 6. Non-Functional Requirements

### 6.1 Security

- JWT bearer required for protected endpoints
- role and ownership checks enforced in service logic
- no plaintext PII in audit change payloads (masked fields)

### 6.2 Reliability

- transactional outbox for logs and emails
- asynchronous GDPR erasure orchestration with persisted retry/dead-letter state
- retry with exponential backoff + jitter
- DLQ/dead-letter handling paths for failure exhaustion

### 6.3 Scalability

- stateless service deployment
- DB-level row locking (`FOR UPDATE SKIP LOCKED`) for safe multi-instance polling/publishing
- optional Redis cache for ownership-scoped reads

### 6.4 Observability

- health/info actuator endpoints
- authenticated inbox metrics endpoint for dead-letter and retry backlog visibility

## 7. HTTP Error Behavior

| Condition | HTTP Status | Error Code |
|---|---:|---|
| Missing/invalid token | 401 | `UNAUTHORIZED` |
| Missing required claims (`sub`, roles where actor resolution required) | 401 | `UNAUTHORIZED` |
| Role not permitted | 403 | `FORBIDDEN` |
| Non-owner AGENT access to client resource | 404 | `NOT_FOUND` |
| Validation failure | 400 | `VALIDATION_ERROR` |
| Internal error | 500 | `INTERNAL_SERVER_ERROR` |

## 8. Acceptance Criteria

- Create client sets `verification_status` to `NOT_VERIFIED`.
- Verification transitions enforce the implemented state machine.
- AGENT ownership is enforced for client mutations.
- ADMIN can list/get clients but cannot mutate client records.
- Reassignment events are processed idempotently by `eventId`.
- Assignment history rows are written for ownership changes.
- Log events are persisted via transactional outbox and published asynchronously.
- Email notifications are persisted via transactional outbox and delivered asynchronously.
- GDPR delete/export endpoints perform implemented erasure orchestration and export behaviors.
- Inbox metrics endpoint reports reassignment dead-letter, GDPR dead-letter, total dead-letter, and due-failed snapshot values.
