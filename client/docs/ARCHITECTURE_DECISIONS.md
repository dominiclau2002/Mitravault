# Architecture Decisions and AI Handoff Notes

This file captures active implementation constraints and decisions not fully represented in `PRD.md` or `README.md`.

Use this as the source of truth for ongoing implementation details and updated scope.

## Current active decisions

### DEC-001: Client service owns only client-profile data
- **Date:** 2026-02-19
- **Status:** active
- **Decision:** This service accesses only client profile and client-domain audit flow data.
- **Implication:**
  - No account table access.
  - No user/agent/admin database access.
  - No cross-service direct DB reads/writes.

### DEC-002: Account operations are out of scope
- **Date:** 2026-02-19
- **Status:** active
- **Decision:** Account lifecycle operations are not part of Client Service.
- **Implication:**
  - `CreateAccount` and `DeleteAccount` are handled by Account Service.

### DEC-003: Ownership enforcement uses JWT `sub` to `client.agent_id`
- **Date:** 2026-02-19
- **Status:** active
- **Decision:** Ownership checks compare JWT subject with `client.agent_id`.
- **Implication:**
  - No local `agent` table.
  - `agent_id` stores external identity from User Service domain.

### DEC-004: OpenAPI is optional for REST contract docs
- **Date:** 2026-03-06
- **Status:** active
- **Decision:** OpenAPI/SpringDoc may be adopted, but current manual docs are accepted.
- **Implication:**
  - README/PRD remain the contract reference until OpenAPI is introduced.

### DEC-007: Identity verification execution is delegated to Lambda
- **Date:** 2026-02-19
- **Status:** active
- **Decision:** Verification execution is external; Client Service only stores and enforces status transitions.
- **Implication:**
  - Verification update paths must be trusted and auditable.

### DEC-008: Verification status lifecycle is enforced in service
- **Date:** 2026-02-19
- **Status:** active
- **Decision:** New clients start at `PENDING`; only `PENDING -> VERIFIED` or `PENDING -> REJECTED` are allowed.
- **Implication:**
  - No regression transitions.

### DEC-009: PRD validation rules are mandatory
- **Date:** 2026-02-19
- **Status:** active
- **Decision:** Validation and business rules in PRD are required for create/update flows.
- **Implication:**
  - Invalid payloads return validation errors.

### DEC-010: API security baseline is TLS + JWT bearer
- **Date:** 2026-03-06
- **Status:** active
- **Decision:** Client Service secures APIs with HTTPS/TLS and OAuth2 JWT bearer validation.
- **Implication:**
  - No message-level security protocol is used.

### DEC-011: Audit logs flow via SQS to Lambda to DynamoDB
- **Date:** 2026-02-19
- **Status:** active
- **Decision:** Client Service publishes audit events to SQS; Lambda persists to DynamoDB.
- **Implication:**
  - Client Service does not write directly to DynamoDB.

### DEC-012: Update endpoint supports partial payloads
- **Date:** 2026-02-21
- **Status:** active
- **Decision:** Update operations validate and apply only provided fields.
- **Implication:**
  - Absent fields remain unchanged.

### DEC-014: Human ADMIN users cannot perform client-domain operations
- **Date:** 2026-03-06
- **Status:** active
- **Decision:** ADMIN role is scoped to user-management in User Service, not client CRUD/verify.
- **Implication:**
  - Client-domain API access is AGENT ownership-constrained and trusted service integrations only.

### DEC-015: Disabled-agent reassignment is orchestrated by User Service
- **Date:** 2026-03-06
- **Status:** active
- **Decision:** User Service triggers reassignment asynchronously through SQS events.
- **Implication:**
  - No direct DB access from User Service to Client Service data.

### DEC-016: Reassignment processing is idempotent
- **Date:** 2026-03-06
- **Status:** active
- **Decision:** Reassignment events include `source_event_id` and are processed idempotently.
- **Implication:**
  - Duplicate/replayed events must not cause repeated state changes.

### DEC-017: Ownership history is stored in `client_agent_assignment_history`
- **Date:** 2026-03-06
- **Status:** active
- **Decision:** Client ownership changes are recorded with validity windows and actor metadata.
- **Implication:**
  - `client_id` is a local FK.
  - `agent_id` is external identity data (no cross-service FK).

### DEC-018: REST API contract is the active service contract
- **Date:** 2026-03-06
- **Status:** active
- **Decision:** Service behavior is defined by REST endpoints and JSON payloads.
- **Implication:**
  - Errors map to standard HTTP statuses.

### DEC-019: Audit publish reliability uses transactional outbox with scheduled retries and DLQ fallback
- **Date:** 2026-03-14
- **Status:** active
- **Decision:** Audit events are persisted to `log_outbox` in the same DB transaction as business writes, then asynchronously published to SQS with:
  - batch send (`SendMessageBatch`)
  - exponential backoff + jitter
  - max retry cap
  - DLQ forwarding on retry exhaustion
  - due-time polling with `FOR UPDATE SKIP LOCKED` for multi-instance safety
- **Implication:**
  - Avoids data loss from DB commit/SQS publish partial failures.
  - Prevents duplicate concurrent processing across service replicas.
  - Requires monitoring for outbox backlog and DLQ volume.

## PRD alignment note

Current architecture aligns with PRD on:
- Client-domain scope only
- REST + JWT auth model
- Ownership enforcement and AGENT-only client operations
- Verification lifecycle constraints
- SQS -> Lambda -> DynamoDB audit flow
- Async User Service reassignment orchestration

## Update protocol

When requirements change:
1. Add a new `DEC-xxx` entry instead of silently editing old entries.
2. Mark prior entries as superseded when replaced.
3. Include date, reason, and impacted components/files.
4. Keep `PRD.md` and `README.md` aligned after implementation updates.

<a id="guidelines-for-ai-agents-and-contributors"></a>
## Guidelines for AI agents and contributors

1. Consistency check: verify against `PRD.md` and this file before making changes.
2. Post-coding alignment: compare implementation against these docs.
3. Document updates: update docs when new requirements are introduced.
4. Test documentation: when test flows change, update `README.md`/`TESTING.md`.
5. Code comments: include meaningful class/function comments for non-trivial logic.
6. Whenever tests are updated, make sure to also update the testing documentation [src/test/README.md](../src/test/README.md)
