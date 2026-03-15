# Client Service - REST Testing Guide

End-to-end local test guide for the Client Service using REST endpoints and JWT bearer tokens.

## Scope of this document

- This file focuses on test scenarios, request examples, and expected responses.
- For local infrastructure bootstrap, `.env` values, and operational checks, use [RUNBOOK.md](./RUNBOOK.md).

## Before running tests

Complete local setup from [RUNBOOK.md](./RUNBOOK.md), section `1) Local run and validation`:
- prerequisites
- `.env` configuration
- dependency startup (Postgres, LocalStack, Cognito simulator, Redis)
- service startup (`mvn spring-boot:run` or `docker compose up --build`)

Then continue here for endpoint-level verification.

## Step 1: Get an AGENT token

PowerShell:

```powershell
$AGENT_TOKEN = (Invoke-RestMethod "http://localhost:9999/token?sub=agent-1&groups=AGENT&issuer=http://localhost:9999").access_token
```

Bash:

```bash
export AGENT_TOKEN=$(curl -s "http://localhost:9999/token?sub=agent-1&groups=AGENT&issuer=http://localhost:9999" | jq -r .access_token)
```

## Step 2: Create a client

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

Expected: `201 Created` with JSON:

```json
{"id": 1}
```

Save `clientId`.

## Step 3: List my clients

```bash
curl -X GET "http://localhost:8080/api/v1/clients" \
  -H "Authorization: Bearer $AGENT_TOKEN"
```

Expected: `200 OK` with an array response that includes the created `clientId`.

## Step 4: Get the client

```bash
curl -X GET "http://localhost:8080/api/v1/clients/1" \
  -H "Authorization: Bearer $AGENT_TOKEN"
```

Expected: `200 OK` with client JSON and `verificationStatus = PENDING`.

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

Expected: `200 OK` with JSON:

```json
{"id": 1}
```

## Step 6: Verification status update (`/verify`)

```bash
curl -X PATCH "http://localhost:8080/api/v1/clients/1/verify" \
  -H "Authorization: Bearer $AGENT_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{
    "verificationStatus":"VERIFIED"
  }'
```

Expected: `200 OK` and response JSON with `verificationStatus = VERIFIED`.

## Step 7: Delete client

```bash
curl -X DELETE "http://localhost:8080/api/v1/clients/1" \
  -H "Authorization: Bearer $AGENT_TOKEN"
```

Expected: `200 OK`:

```json
{"deleted": true}
```

## Negative tests

1. Missing token
- Call any `/api/v1/clients/*` endpoint without `Authorization` header.
- Expected: `401 Unauthorized`.

2. Invalid verification transition
- Call `/api/v1/clients/{id}/verify` with `"verificationStatus":"PENDING"` or try changing a non-`PENDING` state.
- Expected: `400 Bad Request`.

3. Ownership violation
- Use a different AGENT token (`sub=agent-2`) against a client owned by `agent-1`.
- Expected: `404 Not Found` (ownership-scoped lookup does not disclose existence).

## Reassignment inbox test

Use the reassignment validation flow in [RUNBOOK.md](./RUNBOOK.md), section `Validate reassignment inbox flow locally`.

## Quick reference

| Endpoint | URL |
|---|---|
| Create client | `POST http://localhost:8080/api/v1/clients` |
| List my clients | `GET http://localhost:8080/api/v1/clients` |
| Get client | `GET http://localhost:8080/api/v1/clients/{clientId}` |
| Patch client | `PATCH http://localhost:8080/api/v1/clients/{clientId}` |
| Put client | `PUT http://localhost:8080/api/v1/clients/{clientId}` |
| Verify client | `PATCH http://localhost:8080/api/v1/clients/{clientId}/verify` |
| Delete client | `DELETE http://localhost:8080/api/v1/clients/{clientId}` |
| Health | `GET http://localhost:8080/actuator/health` |
| Token issuer | `http://localhost:9999/token?sub=X&groups=AGENT` |
| OAuth2 token (service) | `POST http://localhost:9999/oauth2/token` |
| Adminer | `http://localhost:8081` |
| Reassignment inbox queue | `http://localhost:4566/000000000000/client-agent-reassignment` |
