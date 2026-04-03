# Architecture Decisions and AI Handoff Notes

This document captures implementation-level decisions that are active in the current codebase.

## Current active decisions

### DEC-001: Client service owns only client-domain relational data
- Date: 2026-02-19
- Status: active
- Decision: This service owns the `client` schema and related local operational tables (`log_outbox`, `email_outbox`, `client_agent_assignment_history`, `client_reassignment_inbox`, `gdpr_erasure_job`).
- Implication:
  - No direct reads/writes to User Service, Account Service, or Transaction Service databases.

### DEC-002: Account lifecycle operations are out of scope
- Date: 2026-02-19
- Status: active
- Decision: `CreateAccount` and `DeleteAccount` remain Account Service responsibilities.
- Implication:
  - Client Service only calls account APIs where needed (for GDPR workflows).

### DEC-003: Ownership identity comes from JWT `sub`
- Date: 2026-02-19
- Status: active
- Decision: `client.agent_id` stores external identity from JWT `sub`.
- Implication:
  - No local agent table or FK to User Service DB.

### DEC-007: Verification execution is external, status state machine is internal
- Date: 2026-02-19
- Status: active
- Decision: Client Service stores and enforces verification state transitions.
- Implication:
  - Verification orchestration can be external, but transition enforcement is service-owned.

### DEC-008: Verification lifecycle is `NOT_VERIFIED -> PENDING -> VERIFIED/REJECTED`
- Date: 2026-04-02
- Status: active
- Supersedes: prior DEC-008 wording that started at `PENDING`
- Decision:
  - New clients are created with `verification_status=NOT_VERIFIED`.
  - Allowed transitions:
    - `NOT_VERIFIED -> PENDING`
    - `PENDING -> VERIFIED`
    - `PENDING -> REJECTED`
- Implication:
  - Direct `NOT_VERIFIED -> VERIFIED/REJECTED` is rejected.
  - Regression transitions are rejected.

### DEC-010: API security baseline is JWT bearer with issuer/JWKS validation
- Date: 2026-03-06
- Status: active
- Decision: APIs are secured as OAuth2 resource server endpoints.
- Implication:
  - Actuator health/info endpoints are public.
  - `/api/v1/**` endpoints require valid JWT authentication.

### DEC-011: Logs flow uses transactional outbox -> SQS -> downstream persistence
- Date: 2026-02-19
- Status: active
- Decision: Service writes log messages to `log_outbox` in DB transactions; publisher sends to SQS asynchronously.
- Implication:
  - No direct DynamoDB writes from client-domain transactions.

### DEC-012: PUT and PATCH both execute partial merge updates
- Date: 2026-02-21
- Status: active
- Decision: `PUT /clients/{id}` and `PATCH /clients/{id}` both call the same partial-update service path.
- Implication:
  - Only provided non-blank fields are updated.

### DEC-014: ADMIN role has read-only visibility, not client mutation rights
- Date: 2026-04-02
- Status: active
- Supersedes: prior DEC-014 wording that denied all client-domain operations to ADMIN
- Decision:
  - `ADMIN` can list/get clients.
  - `ADMIN` cannot create/update/delete/verify/gdpr-delete/export client records.
- Implication:
  - AGENT ownership enforcement remains for mutating client endpoints.

### DEC-015: Disabled-agent reassignment is asynchronous from User Service via SQS
- Date: 2026-03-06
- Status: active
- Decision: User Service publishes reassignment events; Client Service consumes via inbox pattern.
- Implication:
  - No direct DB access from User Service to Client Service.

### DEC-016: Reassignment processing is idempotent by `eventId`
- Date: 2026-03-06
- Status: active
- Decision: `eventId` is the idempotency key persisted in `client_reassignment_inbox`.
- Implication:
  - Duplicate events are acknowledged without duplicate reassignment effects.

### DEC-017: Assignment history is maintained in `client_agent_assignment_history`
- Date: 2026-03-06
- Status: active
- Decision: Ownership changes close previous open row and insert a new current row.
- Implication:
  - One open assignment row per client (`end_at IS NULL`) is enforced.

### DEC-019: Outbox publishers use retry/backoff/jitter and DLQ/dead-letter behavior
- Date: 2026-03-14
- Status: active
- Decision:
  - `log_outbox` publisher retries and forwards exhausted rows to SQS DLQ when configured.
  - `email_outbox` publisher retries and marks exhausted rows as dead-lettered in DB.
- Implication:
  - Operators must monitor backlog, retries, and dead-letter counts.

### DEC-020: GDPR workflows are first-class service endpoints
- Date: 2026-04-02
- Status: active
- Decision:
  - `DELETE /api/v1/clients/{clientId}/gdpr` is the Article 17 erasure entry point.
  - `GET /api/v1/clients/{clientId}/export` produces Article 20 ZIP export.
- Implication:
  - Service owns GDPR workflows and integrates with account/transaction APIs plus audit-query API for log cleanup.

### DEC-021: Inbox metrics endpoint is auth-required and role-agnostic
- Date: 2026-04-02
- Status: active
- Decision: `GET /api/v1/monitoring/inbox` requires authentication but does not require role claims.
- Implication:
  - Service tokens can be used for monitoring automation.

### DEC-022: Admin test-email endpoint exists for pipeline verification
- Date: 2026-04-02
- Status: active
- Decision: `POST /api/v1/monitoring/test-email` enqueues a test email through the full outbox/email transport path.
- Implication:
  - Endpoint is restricted to `ADMIN` role.

### DEC-023: Article 17 delete is asynchronous with persisted retry/dead-letter state
- Date: 2026-04-04
- Status: active
- Supersedes: DEC-020 implementation detail that implied synchronous cascade execution in request path
- Decision:
  - `DELETE /api/v1/clients/{clientId}/gdpr` enqueues erasure work and returns `202 Accepted`.
  - `GET /api/v1/clients/{clientId}/gdpr/{erasureRequestId}` exposes auditable erasure status.
  - Erasure execution is orchestrated via `gdpr_erasure_job` with retry/backoff and `DEAD_LETTER` terminal state.
- Implication:
  - Partial progress is persisted per step and can resume idempotently.
  - Monitoring must include GDPR dead-letter visibility alongside reassignment inbox metrics.

## PRD alignment notes

Current implementation aligns with:
- client-domain data ownership
- JWT auth + role/ownership enforcement
- outbox-based asynchronous messaging patterns
- SQS-driven disabled-agent reassignment flow
- monitoring visibility for inbox dead-letter/backlog

Current implementation details that must remain documented:
- verification starts at `NOT_VERIFIED`
- ADMIN has read-only client visibility
- AGENT owns client mutations

## Update protocol

When behavior changes:
1. Add a new DEC entry (do not silently rewrite historical intent).
2. Mark superseded entries explicitly.
3. Update `PRD.md`, `API.md`, `RUNBOOK.md`, and `TESTING.md` in the same change.
4. If tests change behavior or coverage boundaries, update `src/test/README.md` in the same change.

<a id="guidelines-for-ai-agents-and-contributors"></a>
## Guidelines for AI agents and contributors

1. Verify implementation against `PRD.md` and this file before coding.
2. After coding, re-check doc alignment.
3. Update docs whenever behavior changes.
4. Keep testing docs current with test changes.
5. Add concise comments for non-trivial logic.
