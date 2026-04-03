# Client Service API Documentation

This document is aligned to the current implementation in `client/src/main/java`.

## Base URL

- Local: `http://localhost:8080`
- Client API base path: `/api/v1/clients`
- Monitoring base path: `/api/v1/monitoring`

## Authentication and Authorization

- Protected endpoints require `Authorization: Bearer <jwt>`.
- Public endpoints:
  - `GET /actuator/health/**`
  - `GET /actuator/info`
- JWT validation is handled by Spring OAuth2 resource server:
  - signature/JWKS validation
  - issuer validation
  - expiration validation

### Role and access rules

`RequestActorResolver` is used by client and admin-monitoring endpoints. It requires:
- `sub` claim (non-blank)
- `cognito:groups` claim with at least one supported role (`AGENT`, `ADMIN`, `ROOT_ADMIN` alias to `ADMIN`)

Access behavior:
- `POST /api/v1/clients`: `AGENT` only
- `GET /api/v1/clients`: `AGENT` sees owned clients; `ADMIN` sees all clients
- `GET /api/v1/clients/{clientId}`: `AGENT` owner-only; `ADMIN` can read any client
- `PATCH|PUT|DELETE /api/v1/clients/{clientId}`: `AGENT` owner-only
- `PATCH /api/v1/clients/{clientId}/verify`: `AGENT` owner-only
- `DELETE /api/v1/clients/{clientId}/gdpr`: `AGENT` owner-only
- `GET /api/v1/clients/{clientId}/gdpr/{erasureRequestId}`: `AGENT` owner-only
- `GET /api/v1/clients/{clientId}/export`: `AGENT` owner-only
- `POST /api/v1/monitoring/test-email`: `ADMIN` only
- `GET /api/v1/monitoring/inbox`: any authenticated token (user or service token)

## Common Error Response

```json
{
  "code": "FORBIDDEN",
  "message": "Role not permitted",
  "timestamp": "2026-04-02T08:00:00Z"
}
```

Error codes:
- `VALIDATION_ERROR` -> `400`
- `UNAUTHORIZED` -> `401`
- `FORBIDDEN` -> `403`
- `NOT_FOUND` -> `404`
- `INTERNAL_SERVER_ERROR` -> `500`

## Endpoint Reference

## 0) Inbox Monitoring Metrics

- Method: `GET`
- Path: `/api/v1/monitoring/inbox`
- Auth: required
- Success: `200 OK`

Response model (`InboxMetricsResponse`):
- `reassignmentDeadLetterCount` (long)
- `gdprDeadLetterCount` (long)
- `totalDeadLetterCount` (long)
- `oldestReassignmentDeadLetterAgeMinutes` (long)
- `reassignmentFailedDueCount` (long)
- `observedAt` (ISO-8601 string)

## 1) Send Test Email (Admin)

- Method: `POST`
- Path: `/api/v1/monitoring/test-email`
- Auth: required, `ADMIN` only
- Success: `200 OK`

Response example:

```json
{
  "message": "Test email queued for lauweibin77@gmail.com"
}
```

Notes:
- Current implementation uses a fixed recipient address (`lauweibin77@gmail.com`).
- The email is enqueued to `email_outbox` and delivered asynchronously via configured transport.

## 2) Create Client

- Method: `POST`
- Path: `/api/v1/clients`
- Auth: required, `AGENT` only
- Success: `201 Created`

Response model:

```json
{
  "clientId": 101
}
```

Request model (`ClientWriteRequest`):
- `firstName`, `lastName`: `2-50` letters/spaces
- `dateOfBirth`: past date, age `18-100`
- `gender`: `Male`, `Female`, `Non-binary`, `prefer not to say` (case-insensitive input supported)
- `email`: valid format, unique case-insensitive
- `phone`: normalized to digits only; must be unique; must match country dialing code and country-specific length
- `address`: `5-100` chars
- `country`: required for phone/postal validation
- `postalCode`: country-specific format

Initial verification status on create:
- `NOT_VERIFIED`

Supported country rule set (phone + postal):
- `SG`, `MY`, `ID`, `TH`, `PH`, `VN`, `IN`, `AU`, `US`, `CA`, `GB`

## 3) List Clients

- Method: `GET`
- Path: `/api/v1/clients`
- Auth: required
- Success: `200 OK` with `ClientResponse[]`

Behavior:
- `AGENT`: returns owned clients only (`client.agent_id == jwt.sub`)
- `ADMIN`: returns all clients

Order:
- `clientId` ascending

## 4) Get Client

- Method: `GET`
- Path: `/api/v1/clients/{clientId}`
- Auth: required
- Success: `200 OK` with `ClientResponse`

Behavior:
- `AGENT`: owner-scoped lookup only
- `ADMIN`: direct lookup by id

## 5) Patch Client

- Method: `PATCH`
- Path: `/api/v1/clients/{clientId}`
- Auth: required, `AGENT` owner-only
- Success: `200 OK`

Response:

```json
{
  "clientId": 1
}
```

Patch semantics:
- partial merge
- only provided non-blank fields are updated
- validations and normalization are applied to provided fields

## 6) Put Client

- Method: `PUT`
- Path: `/api/v1/clients/{clientId}`
- Auth: required, `AGENT` owner-only
- Success: `200 OK`

Current implementation detail:
- uses the same service path as `PATCH` (partial-merge behavior)

## 7) Update Verification Status

- Method: `PATCH`
- Path: `/api/v1/clients/{clientId}/verify`
- Auth: required, `AGENT` owner-only
- Success: `200 OK` with updated `ClientResponse`

Request model:

```json
{
  "verificationStatus": "PENDING"
}
```

Allowed transitions:
- `NOT_VERIFIED -> PENDING`
- `PENDING -> VERIFIED`
- `PENDING -> REJECTED`

All other transitions are rejected with `400 VALIDATION_ERROR`.

## 8) Delete Client

- Method: `DELETE`
- Path: `/api/v1/clients/{clientId}`
- Auth: required, `AGENT` owner-only
- Success: `200 OK`

```json
{
  "deleted": true
}
```

## 9) GDPR Delete Client Data (Article 17)

- Method: `DELETE`
- Path: `/api/v1/clients/{clientId}/gdpr`
- Auth: required, `AGENT` owner-only
- Success: `202 Accepted`

Behavior:
- enqueues a GDPR erasure job and returns an `erasureRequestId`
- background orchestrator executes steps with retry/backoff+jitter:
  - account delete
  - transaction delete
  - audit log delete (via audit-query service endpoint)
  - local assignment history/client row delete
- on retry exhaustion, job is marked `DEAD_LETTER`

Response model (`GdprErasureJobResponse`):
- `erasureRequestId` (string)
- `clientId` (long)
- `status` (`PENDING|IN_PROGRESS|FAILED|DEAD_LETTER|COMPLETED`)
- `accountsStatus`, `transactionsStatus`, `auditLogsStatus`, `clientStatus` (`PENDING|FAILED|SUCCEEDED`)
- `attemptCount` (int)
- `lastError` (string|null)
- `deadLettered` (boolean)
- `createdAt`, `updatedAt`, `completedAt` (ISO-8601 string|null)

## 9a) GDPR Erasure Status (Article 17)

- Method: `GET`
- Path: `/api/v1/clients/{clientId}/gdpr/{erasureRequestId}`
- Auth: required, `AGENT` owner-only
- Success: `200 OK`

Returns the same `GdprErasureJobResponse` shape as enqueue.

## 10) GDPR Export Client Data (Article 20)

- Method: `GET`
- Path: `/api/v1/clients/{clientId}/export`
- Auth: required, `AGENT` owner-only
- Success: `200 OK`
- Content-Type: `application/zip`
- Content-Disposition: `attachment; filename="client-{clientId}-data.zip"`

ZIP entries currently produced:
- `profile.json`
- `accounts.json`
- `transactions.csv`

## Shared Response Model

`ClientResponse`:

```json
{
  "clientId": 1,
  "firstName": "Jane",
  "lastName": "Doe",
  "dateOfBirth": "1995-02-10",
  "gender": "Female",
  "email": "jane.doe@example.com",
  "phone": "6591234567",
  "address": "1 Market Street",
  "city": "Singapore",
  "state": "Central",
  "country": "SG",
  "postalCode": "048946",
  "verificationStatus": "NOT_VERIFIED"
}
```

# Message Queue Schemas

## Logs outbox -> SQS message

Current payload shape (`LogMessage`):

```json
{
  "id": "uuid",
  "crudType": "CREATE|READ|UPDATE|DELETE",
  "changes": [
    {
      "field": "firstName",
      "before": "L**",
      "after": "T**"
    }
  ],
  "agentId": "agent-123",
  "adminId": "admin-9",
  "clientId": 42,
  "eventTimestamp": "2026-04-02T08:15:00Z"
}
```

Rules:
- `CREATE`, `READ`, `DELETE`: `changes` is typically empty (`[]`)
- `UPDATE`: only changed attributes are included
- values in `changes` are masked using `PiiMasker`

Masking policy:
- raw (not masked): `verificationStatus`, `agentId`, `clientId`, `gender`, `country`, `state`, `city`
- name fields: first char + mask remainder
- email: first char + `***` for local/domain labels, preserve TLD
- phone: keep last 4 digits, mask prefix
- address: `[REDACTED]`
- date of birth: `YYYY-**-**`
- postal code: first 2 chars + mask remainder
- unknown fields: `[REDACTED]`

## Disabled-agent reassignment event (consumed from SQS)

Canonical shape:

```json
{
  "eventId": "evt-2026-04-02-001",
  "disabledAgentId": "agent-123",
  "replacementAgentIds": ["agent-200", "agent-300"],
  "agentEmails": {
    "agent-200": "agent200@example.com",
    "agent-300": "agent300@example.com"
  },
  "changedBy": "admin-9",
  "changeReason": "agent_disabled",
  "occurredAt": "2026-04-02T07:00:00Z"
}
```

Accepted aliases:
- `source_event_id` / `sourceEventId` -> `eventId`
- `disabled_agent_id` -> `disabledAgentId`
- `replacement_agent_ids` / `targetAgentIds` -> `replacementAgentIds`
- `agent_emails` -> `agentEmails`
- `changed_by` / `adminId` / `disabledByAdminId` -> `changedBy`
- `change_reason` / `reason` -> `changeReason`
- `occurred_at` -> `occurredAt`

Validation rules:
- `eventId` required, non-blank
- `disabledAgentId` required, non-blank
- `replacementAgentIds` required, not empty, at least one non-blank target
- disabled agent id cannot appear in replacement list

Processing model:
- SQS poller persists valid message to `client_reassignment_inbox`, then acks queue message
- duplicate `eventId` is treated as idempotent and acked
- processor retries business failures from DB with backoff+jitter
- retry exhaustion marks row `DEAD_LETTER`
- `PROCESSED` rows are cleanup-pruned by retention policy

## Email notification SQS payload

When SQS transport is active for email, payload is:

```json
{
  "to": "recipient@example.com",
  "subject": "Subject text",
  "body": "Plain text body"
}
```

# Quick Error Scenarios

- Missing token on `/api/v1/**` -> `401`
- Missing `sub`/roles on endpoints that resolve `RequestActor` -> `401`
- AGENT accessing non-owned client -> `404` (ownership-scoped lookup)
- Invalid payload or invalid verification transition -> `400`
