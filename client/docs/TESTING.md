# Client Service REST Testing Guide

End-to-end local test guide for Client Service endpoints with JWT bearer auth.

## Scope

- Endpoint-level validation scenarios and expected responses.
- For environment bootstrap and deployment operations, use `docs/RUNBOOK.md`.

## Before running tests

Complete setup from `docs/RUNBOOK.md` section `1) Local run and validation`.

## Step 1: Get tokens

AGENT token (owns client operations):

```powershell
$AGENT_TOKEN = (Invoke-RestMethod "http://localhost:9999/token?sub=agent-1&groups=AGENT&issuer=http://localhost:9999").access_token
```

ADMIN token (monitoring and admin checks):

```powershell
$ADMIN_TOKEN = (Invoke-RestMethod "http://localhost:9999/token?sub=admin-1&groups=ADMIN&issuer=http://localhost:9999").access_token
```

Service token example for monitoring (optional):

```powershell
$SERVICE_TOKEN = (Invoke-RestMethod -Method Post "http://localhost:9999/oauth2/token" `
  -Headers @{ Authorization = "Basic " + [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes("metrics-checker-local:metrics-checker-local-secret")) } `
  -ContentType "application/x-www-form-urlencoded" `
  -Body "grant_type=client_credentials&scope=monitoring.inbox.read").access_token
```

## Step 2: Create a client (AGENT)

```bash
curl -X POST "http://localhost:8080/api/v1/clients" \
  -H "Authorization: Bearer $AGENT_TOKEN" \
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

Expected:
- `201 Created`
- body contains `clientId`

```json
{"clientId": 1}
```

Save `clientId` for subsequent steps.

## Step 3: List clients

As AGENT:

```bash
curl -X GET "http://localhost:8080/api/v1/clients" \
  -H "Authorization: Bearer $AGENT_TOKEN"
```

Expected:
- `200 OK`
- includes created client only for that AGENT owner context

As ADMIN:

```bash
curl -X GET "http://localhost:8080/api/v1/clients" \
  -H "Authorization: Bearer $ADMIN_TOKEN"
```

Expected:
- `200 OK`
- returns all clients

## Step 4: Get client by id

```bash
curl -X GET "http://localhost:8080/api/v1/clients/1" \
  -H "Authorization: Bearer $AGENT_TOKEN"
```

Expected:
- `200 OK`
- `verificationStatus` starts as `NOT_VERIFIED`

## Step 5: Partial update (PATCH)

```bash
curl -X PATCH "http://localhost:8080/api/v1/clients/1" \
  -H "Authorization: Bearer $AGENT_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{
    "phone":"6591234568",
    "postalCode":"018989"
  }'
```

Expected:
- `200 OK`

```json
{"clientId": 1}
```

## Step 6: Verification transitions

1) `NOT_VERIFIED -> PENDING`

```bash
curl -X PATCH "http://localhost:8080/api/v1/clients/1/verify" \
  -H "Authorization: Bearer $AGENT_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"verificationStatus":"PENDING"}'
```

Expected: `200 OK`, returned client has `verificationStatus = PENDING`.

2) `PENDING -> VERIFIED` (or `REJECTED`)

```bash
curl -X PATCH "http://localhost:8080/api/v1/clients/1/verify" \
  -H "Authorization: Bearer $AGENT_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"verificationStatus":"VERIFIED"}'
```

Expected: `200 OK`, returned client has `verificationStatus = VERIFIED`.

## Step 7: Export client data (GDPR Article 20)

```bash
curl -X GET "http://localhost:8080/api/v1/clients/1/export" \
  -H "Authorization: Bearer $AGENT_TOKEN" \
  -o client-1-data.zip
```

Expected:
- `200 OK`
- `Content-Type: application/zip`
- attachment filename `client-1-data.zip`

## Step 8: GDPR delete client data (Article 17)

```bash
curl -X DELETE "http://localhost:8080/api/v1/clients/1/gdpr" \
  -H "Authorization: Bearer $AGENT_TOKEN"
```

Expected:
- `202 Accepted`
- response includes `erasureRequestId` and current job step statuses

```json
{
  "erasureRequestId": "c0ec23d0-0b2c-43f9-a72d-77d6e97fd63e",
  "clientId": 1,
  "status": "PENDING"
}
```

## Step 9: GDPR erasure status

```bash
curl -X GET "http://localhost:8080/api/v1/clients/1/gdpr/<erasureRequestId>" \
  -H "Authorization: Bearer $AGENT_TOKEN"
```

Expected:
- `200 OK`
- status progresses through `PENDING/IN_PROGRESS` to `COMPLETED` (or `DEAD_LETTER` on retry exhaustion)

## Step 10: Delete client (standard)

Use this only if you did not already run GDPR delete for that `clientId`.

```bash
curl -X DELETE "http://localhost:8080/api/v1/clients/1" \
  -H "Authorization: Bearer $AGENT_TOKEN"
```

Expected:
- `200 OK`

```json
{"deleted": true}
```

## Step 11: Monitoring endpoints

Inbox metrics:

```bash
curl -X GET "http://localhost:8080/api/v1/monitoring/inbox" \
  -H "Authorization: Bearer $SERVICE_TOKEN"
```

Expected: `200 OK` with `reassignmentDeadLetterCount`, `gdprDeadLetterCount`, `totalDeadLetterCount`, `oldestReassignmentDeadLetterAgeMinutes`, `reassignmentFailedDueCount`, `observedAt`.

Admin test-email:

```bash
curl -X POST "http://localhost:8080/api/v1/monitoring/test-email" \
  -H "Authorization: Bearer $ADMIN_TOKEN"
```

Expected: `200 OK` with `message` confirming queued test email.

## Negative tests

1. Missing token
- Any `/api/v1/**` endpoint without bearer token.
- Expected: `401 Unauthorized`.

2. Missing required claims on actor-resolved endpoints
- Missing `sub` or `cognito:groups` for client/admin-monitoring endpoints.
- Expected: `401 Unauthorized`.

3. Ownership boundary
- Use AGENT token for a client owned by another AGENT.
- Expected: `404 Not Found`.

4. Invalid verification transition
- Example: attempt `NOT_VERIFIED -> VERIFIED` directly.
- Expected: `400 Bad Request`.

5. Role restrictions
- AGENT calling `POST /api/v1/monitoring/test-email`.
- Expected: `403 Forbidden`.

## Reassignment inbox test

Use `docs/RUNBOOK.md` section `Validate reassignment inbox flow locally`.

## Quick reference

| Endpoint | URL |
|---|---|
| Create client | `POST http://localhost:8080/api/v1/clients` |
| List clients | `GET http://localhost:8080/api/v1/clients` |
| Get client | `GET http://localhost:8080/api/v1/clients/{clientId}` |
| Patch client | `PATCH http://localhost:8080/api/v1/clients/{clientId}` |
| Put client | `PUT http://localhost:8080/api/v1/clients/{clientId}` |
| Verify client | `PATCH http://localhost:8080/api/v1/clients/{clientId}/verify` |
| Export client (GDPR) | `GET http://localhost:8080/api/v1/clients/{clientId}/export` |
| GDPR delete | `DELETE http://localhost:8080/api/v1/clients/{clientId}/gdpr` |
| GDPR delete status | `GET http://localhost:8080/api/v1/clients/{clientId}/gdpr/{erasureRequestId}` |
| Delete client | `DELETE http://localhost:8080/api/v1/clients/{clientId}` |
| Inbox metrics | `GET http://localhost:8080/api/v1/monitoring/inbox` |
| Admin test-email | `POST http://localhost:8080/api/v1/monitoring/test-email` |
| Health | `GET http://localhost:8080/actuator/health` |
| Cognito simulator token | `http://localhost:9999/token?sub=X&groups=AGENT` |
| OAuth2 service token | `POST http://localhost:9999/oauth2/token` |
| Adminer | `http://localhost:8081` |
