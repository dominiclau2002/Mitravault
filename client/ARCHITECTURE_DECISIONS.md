# Architecture Decisions and AI Handoff Notes

This file captures active implementation constraints and decisions that are not fully represented in `PRD.md` or `README.md`.

Use this as the source of truth for ongoing implementation details and updated scope.  
If this file conflicts with earlier assumptions, this file is the latest decision log.

## Current active decisions

### DEC-001: Client service owns only client-profile data
- **Date:** 2026-02-19
- **Status:** active
- **Decision:** This microservice must access only the client profile database and audit data relevant to client profile operations.
- **Implication:**
  - No account table access in this service.
  - No user/agent/admin database access in this service.
  - No internal agent or account CRUD persistence in this service.

### DEC-002: Account operations removed from client service contract
- **Date:** 2026-02-19
- **Status:** active
- **Decision:** SOAP operations for account management are intentionally not part of this service.
- **Implication:**
  - `CreateAccount` and `DeleteAccount` are removed from the SOAP endpoint implementation and XSD contract.
  - Any account-related capability should live in a separate service.

### DEC-003: Ownership enforcement is JWT-to-client mapping only
- **Date:** 2026-02-19
- **Status:** active
- **Decision:** Ownership checks use JWT `sub` against `client.agent_id` stored in the client table.
- **Implication:**
  - No foreign key to an `agent` table.
  - No local agent entity/repository requirement.
  - Service checks ownership directly from client record data.

### DEC-004: SOAP namespace is a stable contract identifier
- **Date:** 2026-02-19
- **Status:** active
- **Decision:** `http://scrooge.com/clientservice/schema` is a contract identity, not an environment URL.
- **Implication:**
  - Keep namespace stable across dev/stage/prod.
  - Do not bind namespace to environment variables unless intentionally versioning contract.
  - Host and deployment environment are controlled by runtime URL/config, not namespace.

### DEC-005: Custom Spring config keys are intentional
- **Date:** 2026-02-19
- **Status:** active
- **Decision:** `client-service.soap.*` is a custom property group.
- **Implication:**
  - Additional Spring configuration metadata is present so IDE tooling recognizes the keys.
  - This is expected and should be maintained if new keys are added.

### DEC-006: No SpringDoc/OpenAPI configuration in this SOAP service
- **Date:** 2026-02-19
- **Status:** active
- **Decision:** SpringDoc is not part of this service stack.
- **Implication:**
  - Do not add `springdoc.*` settings unless SpringDoc dependencies are intentionally introduced.

### DEC-007: Identity verification execution is delegated to Lambda
- **Date:** 2026-02-19
- **Status:** active
- **Decision:** Identity verification is performed by an external AWS Lambda-based verification component, not by Client Service internals.
- **Implication:**
  - Client Service stores and updates verification status only.
  - Verification update calls must come from trusted integration paths.
  - Client Service must enforce transition rules and audit status changes.

### DEC-008: Verification status lifecycle is enforced by Client Service
- **Date:** 2026-02-19
- **Status:** active
- **Decision:** New client records start at `PENDING`; allowed transitions are `PENDING -> VERIFIED` and `PENDING -> REJECTED`.
- **Implication:**
  - No state regression is allowed once status leaves `PENDING`.
  - Transition validation is mandatory in service logic.
  - Invalid transitions must return validation/forbidden errors as appropriate.

### DEC-009: Client profile validation rules are mandatory
- **Date:** 2026-02-19
- **Status:** active
- **Decision:** Field and business validations in PRD are required and not optional.
- **Implication:**
  - Create and update operations must enforce data format and business constraints.
  - Violations must return `Client.ValidationError`.

### DEC-010: WS-Security encryption is required for sensitive payloads
- **Date:** 2026-02-19
- **Status:** active
- **Decision:** XML encryption is required for PII and other sensitive data in SOAP messages.
- **Implication:**
  - WS-Security configuration must enforce encryption policy, not only signature/timestamp.
  - Security verification should fail requests/responses that violate encryption requirements.

### DEC-011: Audit logs flow via SQS to Lambda to DynamoDB
- **Date:** 2026-02-19
- **Status:** active
- **Decision:** Client Service sends audit log messages to SQS. A Lambda logging service consumes from SQS and writes to DynamoDB. The service does not write directly to DynamoDB.
- **Implication:**
  - Client Service depends on SQS (not DynamoDB).
  - SQS queue URL is required for logging (`client-service.log.sqs.queue-url`).
  - Lambda is responsible for DynamoDB write logic, table creation, and schema.
  - When queue URL is not configured, logging is a no-op.

### DEC-012: UpdateClient supports partial payloads (PATCH-like)
- **Date:** 2026-02-21
- **Status:** active
- **Decision:** UpdateClient accepts partial fields; only present fields are validated and merged. Omitted fields keep existing values.
- **Implication:**
  - clientId is always required.
  - firstName, lastName, dateOfBirth, gender, email, phone, address, city, state, country, postalCode are optional.
  - Validation applies only to fields present in the request.
  - CreateClient still requires full payload.

### DEC-013: Admins cannot create clients; agents only; agent_id is required
- **Date:** 2026-02-19
- **Status:** active
- **Decision:** CreateClient is permitted only for AGENT role. Admins have Get/Update/Delete access to all clients but cannot create clients. Every client must have a non-null `agent_id` (corresponding agent).
- **Implication:**
  - CreateClient must return `Client.Forbidden` when caller has ADMIN role.
  - `agent_id` column is NOT NULL in client table.
  - OwnershipGuard / service logic must enforce admin-create restriction.

## PRD alignment note

The PRD has been updated to match current architecture boundaries:
- No account management in Client Service.
- Verification execution delegated to Lambda.
- Verification status lifecycle enforced in Client Service.
- Encryption required for sensitive SOAP data.
- Audit logs: Client Service → SQS → Lambda → DynamoDB.

## Update protocol

When requirements change:
1. Add a new `DEC-xxx` entry instead of silently editing old entries.
2. Mark prior entries as `superseded` when replaced.
3. Include date, reason, and impacted components/files.
4. Keep PRD/README aligned later, but prioritize this file for active implementation truth.

<a id="guidelines-for-ai-agents-and-contributors"></a>
## Guidelines for AI agents and contributors

For anyone adding to this repo using AI agents, please include some form of the rules below, or add useful rules you have that are not included here.

1. **Consistency check** — Always verify against `PRD.md` and `ARCHITECTURE_DECISIONS.md` before proceeding. If information is inconsistent, flag it to the user.
2. **Post-coding alignment** — After coding, compare the implementation with these documents to ensure it aligns.
3. **Document updates** — When new information is supplied by the user, update PRD, ARCHITECTURE_DECISIONS, or other docs accordingly.
4. **Test documentation** — When updating tests, update the README in the test folder (`src/test/README.md`) accordingly.
5. **Code comments** — Generated code must include class-level and function-level comments (skip for trivial functions). When replacing code with comments, match existing style and add a brief summary above each function.
