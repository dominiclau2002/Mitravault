# Client Service - REST Testing Guide

End-to-end local test guide for the Client Service using REST endpoints and JWT bearer tokens.

## Prerequisites

- Java 17+, Maven
- Docker and Docker Compose
- `curl` (or Postman)

## Step 1: Start infrastructure

From the `client/` directory:

```bash
docker compose up -d postgres adminer localstack cognito-simulator redis
```

This starts PostgreSQL, LocalStack (SQS), Adminer, and the Cognito simulator.
LocalStack startup hooks auto-create:
- `logs`
- `logs-dlq`
- `client-agent-reassignment`
- `client-agent-reassignment-dlq`

## Step 2: Prepare environment

```bash
cd client
cp .env.example .env
```

Ensure these are set for local usage:
- `COGNITO_ISSUER_URI=http://localhost:9999`
- `COGNITO_JWKS_URI=http://localhost:9999/.well-known/jwks.json`
- `COGNITO_JWKS_CACHE_TTL=300s`
- `LOG_SQS_QUEUE_URL=http://localhost:4566/000000000000/logs`
- `LOG_SQS_DLQ_QUEUE_URL=http://localhost:4566/000000000000/logs-dlq`
- `SQS_ENDPOINT=http://localhost:4566`
- `REASSIGNMENT_SQS_QUEUE_URL=http://localhost:4566/000000000000/client-agent-reassignment`

## Step 3: Start the service

```bash
cd client
mvn spring-boot:run "-Dspring-boot.run.profiles=dev"
```

Wait for `Started ClientServiceApplication`.

## Step 4: Get an AGENT token

PowerShell:

```powershell
$AGENT_TOKEN = (Invoke-RestMethod "http://localhost:9999/token?sub=agent-1&groups=AGENT&issuer=http://localhost:9999").access_token
```

Bash:

```bash
export AGENT_TOKEN=$(curl -s "http://localhost:9999/token?sub=agent-1&groups=AGENT&issuer=http://localhost:9999" | jq -r .access_token)
```

## Step 5: Create a client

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

## Step 6: Get the client

```bash
curl -X GET "http://localhost:8080/api/v1/clients/1" \
  -H "Authorization: Bearer $AGENT_TOKEN"
```

Expected: `200 OK` with client JSON and `verificationStatus` = `PENDING`.

## Step 7: Partial update (PATCH)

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

## Step 8: Verification status update (`/verify`)

```bash
curl -X PATCH "http://localhost:8080/api/v1/clients/1/verify" \
  -H "Authorization: Bearer $AGENT_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{
    "verificationStatus":"VERIFIED"
  }'
```

Expected: `200 OK` and response JSON with `verificationStatus` set to `VERIFIED`.

## Step 9: Delete client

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

## Reassignment inbox test (from User Service event)

Send a test disabled-agent event directly to inbox queue:

```powershell
docker compose exec localstack awslocal sqs send-message `
  --queue-url http://localstack:4566/000000000000/client-agent-reassignment `
  --message-body "{\"eventId\":\"evt-test-001\",\"disabledAgentId\":\"agent-1\",\"replacementAgentIds\":[\"agent-2\",\"agent-3\"],\"changedBy\":\"admin-1\",\"changeReason\":\"agent_disabled\"}"
```

Check processing logs:

```powershell
docker compose logs --since=5m client-service | findstr /I "Processed reassignment event Failed to process reassignment"
```

Check inbox table (ingested + processed states):

```powershell
docker compose exec postgres psql -U postgres -d scrooge_bank -c "SELECT event_id, status, retry_count, next_attempt_at, processed_at, reassigned_count FROM client_reassignment_inbox ORDER BY COALESCE(processed_at, next_attempt_at) DESC LIMIT 20;"
```

## Quick reference

| Endpoint | URL |
|---|---|
| Create client | `POST http://localhost:8080/api/v1/clients` |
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

