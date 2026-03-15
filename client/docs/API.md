# Client Service API Documentation

Message queue schemas are documented at [Message Queue Schemas](#message-queue-schemas).

## Base URL

- Local: `http://localhost:8080`
- Client CRUD base path: `/api/v1/clients`
- Monitoring endpoint path: `/api/v1/monitoring/inbox`

## Authentication and Authorization

- Protected endpoints require `Authorization: Bearer <jwt>`.
- JWT requirements:
  - `sub` claim is required.
  - `cognito:groups` must include a supported role (`AGENT`, `ADMIN`).
  - `iss` must match service configuration (`COGNITO_ISSUER_URI`).
- Access rules:
  - `POST /api/v1/clients`: `AGENT` only.
  - `GET /api/v1/clients`: owner `AGENT` only (returns clients where `jwt.sub == client.agent_id`).
  - Read/update/delete/verify endpoints: owner `AGENT` only (`jwt.sub == client.agent_id`).
- Public endpoints:
  - `GET /actuator/health`
  - `GET /actuator/info`

Expected JWT example:

```json
{
  "iss": "http://localhost:9999",
  "sub": "agent-1",
  "iat": 1772760000,
  "exp": 1772763600,
  "cognito:groups": ["AGENT"]
}
```

Bearer header format:

```http
Authorization: Bearer eyJhbGciOiJSUzI1NiIsImtpZCI6InNpbXVsYXRvci0xIiwidHlwIjoiSldUIn0.<payload>.<signature>
```

## Common Responses

Error body format:

```json
{
  "code": "FORBIDDEN",
  "message": "Ownership violation",
  "timestamp": "2026-03-06T11:22:33.444Z"
}
```

Error codes:
- `VALIDATION_ERROR` -> `400`
- `UNAUTHORIZED` -> `401`
- `FORBIDDEN` -> `403`
- `NOT_FOUND` -> `404`
- `INTERNAL_SERVER_ERROR` -> `500`

## Endpoints

## 0) Inbox Monitoring Metrics

- Method: `GET`
- Path: `/api/v1/monitoring/inbox`
- Auth: required (`Authorization: Bearer <jwt>`, user token or service token)
- Success:
  - `200 OK`
  - body: `InboxMetricsResponse`

Response model:
- `deadLetterCount` (long): current number of DB rows with `status=DEAD_LETTER`.
- `oldestDeadLetterAgeMinutes` (long): age in minutes since oldest dead-letter row `processedAt`.
- `failedDueCount` (long): number of `FAILED` rows due for retry now (`nextAttemptAt <= now`).
- `observedAt` (string): service snapshot timestamp (`ISO-8601`).

<details>
  <summary>cURL example</summary>

```bash
curl -X GET "http://localhost:8080/api/v1/monitoring/inbox" \
  -H "Authorization: Bearer <token>"
```

</details>

<details>
  <summary>Response body example</summary>

```json
{
  "deadLetterCount": 3,
  "oldestDeadLetterAgeMinutes": 42,
  "failedDueCount": 1,
  "observedAt": "2026-03-15T10:00:00Z"
}
```

</details>

## 1) Create Client

- Method: `POST`
- Path: `/api/v1/clients`
- Auth: required, `AGENT` only
- Success:
  - `201 Created`
  - body: `IdResponse`

Possible errors:
- `400 VALIDATION_ERROR`: invalid payload (for example bad name/date/phone/postal, duplicate email/phone).
- `401 UNAUTHORIZED`: missing/invalid JWT, invalid `iss`, missing `sub`/`cognito:groups`.
- `403 FORBIDDEN`: authenticated user is not allowed to create clients (for example non-AGENT role).
- `500 INTERNAL_SERVER_ERROR`: unexpected server failure.

Request model (`ClientWriteRequest`):
- `firstName`, `lastName`: `2-50` letters/spaces.
- `dateOfBirth`: past date; age between `18` and `100`.
  - format: `YYYY-MM-DD`
- `gender`: `Male`, `Female`, `Non-binary`, `prefer not to say` (case-insensitive input accepted).
- `email`: valid format, unique (case-insensitive).
- `phone`: unique, includes country code.
  - Normalization strips non-digits (`+`, spaces, `-`, parentheses).
  - Country code must match the `country` field (for example `SG` -> phone starts with `65`).
  - Length must match country-specific boundaries (see table below).
- `address`: `5-100` characters.
- `postalCode`:
  - Must match country-specific format.

Supported country rules for phone/postal validation:
- `SG` Singapore: phone prefix `65`, phone length `10`, postal `6 digits`
- `MY` Malaysia: phone prefix `60`, phone length `11-12`, postal `5 digits`
- `ID` Indonesia: phone prefix `62`, phone length `11-13`, postal `5 digits`
- `TH` Thailand: phone prefix `66`, phone length `11`, postal `5 digits`
- `PH` Philippines: phone prefix `63`, phone length `12-13`, postal `4 digits`
- `VN` Vietnam: phone prefix `84`, phone length `11`, postal `6 digits`
- `IN` India: phone prefix `91`, phone length `12`, postal `6 digits`
- `AU` Australia: phone prefix `61`, phone length `11`, postal `4 digits`
- `US` United States: phone prefix `1`, phone length `11`, postal `12345` or `12345-6789`
- `CA` Canada: phone prefix `1`, phone length `11`, postal `A1A 1A1`
- `GB` United Kingdom: phone prefix `44`, phone length `11-12`, postal format like `SW1A 1AA`

Phone number country-code checks and postal-code format checks are enforced for this same country list only:
`SG`, `MY`, `ID`, `TH`, `PH`, `VN`, `IN`, `AU`, `US`, `CA`, `GB`.

Phone normalization examples:

| Input | Normalized value |
|---|---|
| `+65 9123 4567` | `6591234567` |
| `65 9123 4567` | `6591234567` |
| `+65-9123-4567` | `6591234567` |
| `(65) 9123 4567` | `6591234567` |
| `+1 (415) 555-2671` | `14155552671` |
| `14155552671` | `14155552671` |

Uniqueness note:
- If `+65 9123 4567` already exists, creating with `6591234567` (or equivalent variant) fails with `400 VALIDATION_ERROR` (`phone must be unique`).

<details>
  <summary>cURL example</summary>

```bash
curl -X POST "http://localhost:8080/api/v1/clients" \
  -H "Authorization: Bearer <token>" \
  -H "Content-Type: application/json" \
  -d '{
    "firstName":"Jane",
    "lastName":"Doe",
    "dateOfBirth":"1995-02-10",
    "gender":"Female",
    "email":"jane.doe@example.com",
    "phone":"+65 91234567",
    "address":"1 Market Street",
    "city":"Singapore",
    "state":"Central",
    "country":"Singapore",
    "postalCode":"048946"
  }'
```

</details>

<details>
  <summary>Request body example</summary>

```json
{
  "firstName": "Jane",
  "lastName": "Doe",
  "dateOfBirth": "1995-02-10",
  "gender": "Female",
  "email": "jane.doe@example.com",
  "phone": "+65 91234567",
  "address": "1 Market Street",
  "city": "Singapore",
  "state": "Central",
  "country": "Singapore",
  "postalCode": "048946"
}
```

</details>

<details>
  <summary>Response body example</summary>

```json
{
  "clientId": 101
}
```

</details>

## 2) List My Clients

- Method: `GET`
- Path: `/api/v1/clients`
- Auth: required, owner `AGENT` only
- Success:
  - `200 OK`
  - body: `ClientResponse[]` (ordered by `clientId` ascending)

Possible errors:
- `401 UNAUTHORIZED`: missing/invalid JWT, invalid `iss`, missing `sub`/`cognito:groups`.
- `403 FORBIDDEN`: authenticated role not permitted for client-domain read (for example non-AGENT).
- `500 INTERNAL_SERVER_ERROR`: unexpected server failure.

<details>
  <summary>cURL example</summary>

```bash
curl -X GET "http://localhost:8080/api/v1/clients" \
  -H "Authorization: Bearer <token>"
```

</details>

<details>
  <summary>Response body example</summary>

```json
[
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
    "country": "Singapore",
    "postalCode": "048946",
    "verificationStatus": "PENDING"
  },
  {
    "clientId": 2,
    "firstName": "John",
    "lastName": "Smith",
    "dateOfBirth": "1992-06-11",
    "gender": "Male",
    "email": "john.smith@example.com",
    "phone": "6592345678",
    "address": "2 Marina Boulevard",
    "city": "Singapore",
    "state": "Central",
    "country": "Singapore",
    "postalCode": "018987",
    "verificationStatus": "VERIFIED"
  }
]
```

</details>

## 3) Get Client

- Method: `GET`
- Path: `/api/v1/clients/{clientId}`
- Auth: required, owner `AGENT` only
- Path params:
  - `clientId` (long)
- Success:
  - `200 OK`
  - body: `ClientResponse`

Possible errors:
- `400 VALIDATION_ERROR`: missing/invalid `clientId` path value.
- `401 UNAUTHORIZED`: missing/invalid JWT, invalid `iss`, missing `sub`/`cognito:groups`.
- `403 FORBIDDEN`: authenticated role not permitted for client-domain read (for example non-AGENT).
- `404 NOT_FOUND`: client does not exist, or caller does not own it (ownership-scoped lookup).
- `500 INTERNAL_SERVER_ERROR`: unexpected server failure.

<details>
  <summary>cURL example</summary>

```bash
curl -X GET "http://localhost:8080/api/v1/clients/1" \
  -H "Authorization: Bearer <token>"
```

</details>

<details>
  <summary>Path parameter example</summary>

- `clientId=1` -> `GET /api/v1/clients/1`

</details>

<details>
  <summary>Response body example</summary>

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
  "country": "Singapore",
  "postalCode": "048946",
  "verificationStatus": "PENDING"
}
```

</details>

## 4) Patch Client (Partial Update)

- Method: `PATCH`
- Path: `/api/v1/clients/{clientId}`
- Auth: required, owner `AGENT` only
- Success:
  - `200 OK`
  - body: `IdResponse`

Request model (`ClientWriteRequest`, partial fields allowed):
- Only provided non-blank fields are updated.
- Validation rules are the same as Create Client for any field you send.
- Phone normalization and uniqueness rules are the same as Create Client.

Possible errors:
- `400 VALIDATION_ERROR`: invalid patch fields, failed uniqueness checks, invalid `clientId`.
- `401 UNAUTHORIZED`: missing/invalid JWT, invalid `iss`, missing `sub`/`cognito:groups`.
- `403 FORBIDDEN`: authenticated role not permitted for client-domain update (for example non-AGENT).
- `404 NOT_FOUND`: client does not exist, or caller does not own it (ownership-scoped lookup).
- `500 INTERNAL_SERVER_ERROR`: unexpected server failure.

<details>
  <summary>cURL example</summary>

```bash
curl -X PATCH "http://localhost:8080/api/v1/clients/1" \
  -H "Authorization: Bearer <token>" \
  -H "Content-Type: application/json" \
  -d '{
    "phone":"6591234568",
    "postalCode":"018989"
  }'
```

</details>

<details>
  <summary>Request body example</summary>

```json
{
  "phone": "6591234568",
  "postalCode": "018989"
}
```

</details>

<details>
  <summary>Path parameter example</summary>

- `clientId=1` -> `PATCH /api/v1/clients/1`

</details>

<details>
  <summary>Response body example</summary>

```json
{
  "clientId": 1
}
```

</details>

## 5) Put Client

- Method: `PUT`
- Path: `/api/v1/clients/{clientId}`
- Auth: required, owner `AGENT` only
- Success:
  - `200 OK`
  - body: `IdResponse`

Request model (`ClientWriteRequest`):
- Same field rules as Create Client.
- Current implementation uses the same update logic as `PATCH` (partial merge behavior).

Possible errors:
- `400 VALIDATION_ERROR`: invalid payload fields, failed uniqueness checks, invalid `clientId`.
- `401 UNAUTHORIZED`: missing/invalid JWT, invalid `iss`, missing `sub`/`cognito:groups`.
- `403 FORBIDDEN`: authenticated role not permitted for client-domain update (for example non-AGENT).
- `404 NOT_FOUND`: client does not exist, or caller does not own it (ownership-scoped lookup).
- `500 INTERNAL_SERVER_ERROR`: unexpected server failure.

<details>
  <summary>cURL example</summary>

```bash
curl -X PUT "http://localhost:8080/api/v1/clients/1" \
  -H "Authorization: Bearer <token>" \
  -H "Content-Type: application/json" \
  -d '{
    "firstName":"Jane",
    "lastName":"Doe",
    "dateOfBirth":"1995-02-10",
    "gender":"Female",
    "email":"jane.doe@example.com",
    "phone":"+65 91234567",
    "address":"1 Market Street",
    "city":"Singapore",
    "state":"Central",
    "country":"Singapore",
    "postalCode":"048946"
  }'
```

</details>

<details>
  <summary>Request body example</summary>

```json
{
  "firstName": "Jane",
  "lastName": "Doe",
  "dateOfBirth": "1995-02-10",
  "gender": "Female",
  "email": "jane.doe@example.com",
  "phone": "+65 91234567",
  "address": "1 Market Street",
  "city": "Singapore",
  "state": "Central",
  "country": "Singapore",
  "postalCode": "048946"
}
```

</details>

<details>
  <summary>Path parameter example</summary>

- `clientId=1` -> `PUT /api/v1/clients/1`

</details>

<details>
  <summary>Response body example</summary>

```json
{
  "clientId": 1
}
```

</details>

## 6) Update Verification Status

- Method: `PATCH`
- Path: `/api/v1/clients/{clientId}/verify`
- Auth: required, owner `AGENT` only
- Success:
  - `200 OK`
  - body: `ClientResponse` with updated `verificationStatus`

Request model (`UpdateVerificationStatusRequest`):
- `verificationStatus`: `VERIFIED` or `REJECTED` for valid transitions from `PENDING`.
- `PENDING` as target status is rejected.

Possible errors:
- `400 VALIDATION_ERROR`: missing/invalid `verificationStatus`, invalid state transition/regression, invalid `clientId`.
- `401 UNAUTHORIZED`: missing/invalid JWT, invalid `iss`, missing `sub`/`cognito:groups`.
- `403 FORBIDDEN`: authenticated role not permitted for verification update (for example non-AGENT).
- `404 NOT_FOUND`: client does not exist, or caller does not own it (ownership-scoped lookup).
- `500 INTERNAL_SERVER_ERROR`: unexpected server failure.

<details>
  <summary>cURL example</summary>

```bash
curl -X PATCH "http://localhost:8080/api/v1/clients/2/verify" \
  -H "Authorization: Bearer <token>" \
  -H "Content-Type: application/json" \
  -d '{
    "verificationStatus":"VERIFIED"
  }'
```

</details>

<details>
  <summary>Request body example</summary>

```json
{
  "verificationStatus": "VERIFIED"
}
```

</details>

<details>
  <summary>Path parameter example</summary>

- `clientId=2` -> `PATCH /api/v1/clients/2/verify`

</details>

<details>
  <summary>Response body example</summary>

```json
{
  "clientId": 2,
  "firstName": "John",
  "lastName": "Smith",
  "dateOfBirth": "1992-06-11",
  "gender": "Male",
  "email": "john.smith@example.com",
  "phone": "6592345678",
  "address": "2 Marina Boulevard",
  "city": "Singapore",
  "state": "Central",
  "country": "Singapore",
  "postalCode": "018987",
  "verificationStatus": "VERIFIED"
}
```

</details>

## 7) Delete Client

- Method: `DELETE`
- Path: `/api/v1/clients/{clientId}`
- Auth: required, owner `AGENT` only
- Success:
  - `200 OK`
  - body: `DeleteResponse`

Possible errors:
- `400 VALIDATION_ERROR`: invalid `clientId`.
- `401 UNAUTHORIZED`: missing/invalid JWT, invalid `iss`, missing `sub`/`cognito:groups`.
- `403 FORBIDDEN`: authenticated role not permitted for delete (for example non-AGENT).
- `404 NOT_FOUND`: client does not exist, or caller does not own it (ownership-scoped lookup).
- `500 INTERNAL_SERVER_ERROR`: unexpected server failure.

<details>
  <summary>cURL example</summary>

```bash
curl -X DELETE "http://localhost:8080/api/v1/clients/1" \
  -H "Authorization: Bearer <token>"
```

</details>

<details>
  <summary>Path parameter example</summary>

- `clientId=1` -> `DELETE /api/v1/clients/1`

</details>

<details>
  <summary>Response body example</summary>

```json
{
  "deleted": true
}
```

</details>

## Shared Model Reference

### ClientResponse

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
  "country": "Singapore",
  "postalCode": "048946",
  "verificationStatus": "PENDING"
}
```

### IdResponse

```json
{
  "clientId": 1
}
```

### DeleteResponse

```json
{
  "deleted": true
}
```

# Message Queue Schemas

## Logs

Logs are published to SQS by Client Service via the outbox publisher.

Current message shape:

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
  "clientId": 42,
  "eventTimestamp": "2026-03-14T10:11:12.123Z"
}
```

Rules:
- `CREATE`, `READ`, `DELETE`: `changes` is an empty array (`[]`).
- `UPDATE`: changed attributes only; values are masked based on field policy.
- Multiple changed fields are separate objects in `changes`, in deterministic order.
- `eventTimestamp` is in ISO-8601 UTC format

### Masking Strategy

- Raw allowed (non-PII): `verificationStatus`, `agentId`, `clientId`, `gender`, `country`, `state`, `city`
- Name fields (`firstName`, `lastName`): keep first letter, mask the rest
  - `Lee` -> `L**`
- Email: keep first letter of local/domain labels, fixed stars for the rest of each label
  - `John.Tan@Gmail.COM` -> `J***@G***.COM`
- Phone: keep last 4 digits, mask the rest with matching length
  - `6591234567` -> `******4567`
- Address: fully redacted
  - `123 Main Street` -> `[REDACTED]`
- Date of birth: keep year only
  - `1999-04-21` -> `1999-**-**`
- Postal code: keep first 2 characters, mask the rest
  - `123456` -> `12****`

Unknown fields default to full redaction (`[REDACTED]`).

### Example Messages

<details>
  <summary>Create (no field-level changes)</summary>

```json
{
  "id": "d3155d8e-3648-4be9-80f4-ebd9bc590b35",
  "crudType": "CREATE",
  "changes": [],
  "agentId": "agent-1",
  "clientId": 101,
  "eventTimestamp": "2026-03-14T12:00:00Z"
}
```
</details>

<details>
  <summary>Read (no field-level changes)</summary>

```json
{
  "id": "1b44e6b6-f5aa-41ad-a6a7-2ec3b90af51c",
  "crudType": "READ",
  "changes": [],
  "agentId": "agent-1",
  "clientId": 101,
  "eventTimestamp": "2026-03-14T12:01:00Z"
}
```
</details>

<details>
  <summary>Update (multiple attributes, masked)</summary>

```json
{
  "id": "c91fd465-a6e8-4ace-9520-07f46ca5be1a",
  "crudType": "UPDATE",
  "changes": [
    {
      "field": "firstName",
      "before": "L**",
      "after": "T**"
    },
    {
      "field": "email",
      "before": "j***@g***.com",
      "after": "a***@g***.com"
    },
    {
      "field": "phone",
      "before": "******4567",
      "after": "******9999"
    },
    {
      "field": "address",
      "before": "[REDACTED]",
      "after": "[REDACTED]"
    }
  ],
  "agentId": "agent-1",
  "clientId": 101,
  "eventTimestamp": "2026-03-14T12:02:00Z"
}
```
</details>

<details>
  <summary>Delete (no field-level changes)</summary>

```json
{
  "id": "e3858bc9-a9d9-4ca4-a374-931f41dbc523",
  "crudType": "DELETE",
  "changes": [],
  "agentId": "agent-1",
  "clientId": 101,
  "eventTimestamp": "2026-03-14T12:03:00Z"
}
```
</details>

---

## Client Reassignment

Client Service consumes disabled-agent reassignment events from a dedicated SQS inbox queue.

Current message shape:

```json
{
  "eventId": "evt-2026-03-14-001",
  "disabledAgentId": "agent-123",
  "replacementAgentIds": ["agent-200", "agent-300", "agent-400"],
  "changedBy": "admin-9",
  "changeReason": "agent_disabled",
  "occurredAt": "2026-03-14T06:10:00Z"
}
```

Rules:
- `eventId` must be unique and is used for idempotency (inbox table key).
- `eventId` is required and must not be blank.
- `disabledAgentId` is required and must not be blank.
- `replacementAgentIds` must not be empty.
- `replacementAgentIds` must contain at least one non-blank value.
- `disabledAgentId` must not appear in `replacementAgentIds`.
- Client Service reassigns clients from disabled agent across replacement agents using least-loaded distribution with batch tie-break balancing.
- Client Service does not auto-correct invalid reassignment payloads (for example removing bad target IDs). Invalid events fail processing and are dead-lettered according to the flow below.

Aliases accepted by the consumer:
- `source_event_id` / `sourceEventId` for `eventId`
- `disabled_agent_id` for `disabledAgentId`
- `replacement_agent_ids` / `targetAgentIds` for `replacementAgentIds`
- `changed_by` / `adminId` / `disabledByAdminId` for `changedBy`
- `change_reason` / `reason` for `changeReason`
- `occurred_at` for `occurredAt`

Processing behavior:
- Ingestion stage: SQS message is persisted into `client_reassignment_inbox` and then acknowledged (SQS `DeleteMessage`).
- Duplicate `eventId`: treated as already ingested and acknowledged.
- Business stage: separate inbox processor picks due DB rows and runs reassignment.
- Business failures are retried from DB with exponential backoff + jitter.
- Retry exhaustion marks row as `DEAD_LETTER` in Client Service inbox table.
- Processed rows (`PROCESSED`) are cleaned up by scheduled retention (default: 30 days, daily cleanup run).
- Dead-letter rows are retained for investigation and replay workflows (not auto-deleted by default).

Failure-path details:
- Malformed/ingest-invalid payload (for example invalid JSON, missing/blank `eventId` at ingestion): message is NOT acknowledged, remains on SQS, and follows SQS redrive policy to SQS DLQ.
- Business-invalid payload after ingestion (for example `disabledAgentId` included in `replacementAgentIds`): message is already acknowledged from SQS; failure is tracked in `client_reassignment_inbox` with retries, then `DEAD_LETTER` status in DB.

Producer notification semantics:
- SQS does not provide a direct callback to User Service that Client Service accepted/processed a message.
- In current implementation, Client Service does not send an explicit success/failure notification back to User Service.
- Therefore, on payload errors, User Service is not proactively notified by Client Service; operators must observe SQS DLQ/DB dead-letter monitoring.

## Quick Error Scenarios

- Missing token on `/api/v1/**` -> `401`
- Token missing `sub` or `cognito:groups` -> `401`
- Using different agent token on owned resource -> `404`
- Invalid payload (for example bad DOB format/range, bad phone, invalid verification transition) -> `400`
