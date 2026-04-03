# Transaction Service - Scrooge Global Bank CRM

## Overview
Spring Boot 3 REST service for transaction storage, fraud review operations, and global transaction flow views.

Current capabilities:
- Transaction CRUD APIs backed by DynamoDB
- Global view API (`/api/v1/transactions/global-view`) for cross-client map flow data
- Fraud review APIs (`/api/v1/fraud/*`) for pending, flag, and resolve workflows
- Lambda handlers for S3 ingestion, SFTP to EventBridge publishing, and fraud scoring

## Tech Stack
- Java 17
- Spring Boot 3.5.4
- AWS SDK v2 (DynamoDB, S3, SQS, EventBridge)
- Lombok, Jakarta Validation
- Docker + Docker Compose
- DynamoDB Local + LocalStack for local development

## Run Locally (Docker)
From the `transaction/` directory:

```bash
docker compose up --build
```

Services started:
- `transaction-service` on `http://localhost:7001` (host maps to container port `8080`)
- `dynamodb-local` on `http://localhost:8100`
- `localstack` (SQS + EventBridge) on `http://localhost:4666`
- init containers that create the DynamoDB table, SQS queue, and EventBridge bus

Stop:

```bash
docker compose down
```

## API Endpoints
Base URL (docker-compose local): `http://localhost:7001`

| Method | Endpoint | Description |
|--------|----------|-------------|
| GET | `/api/v1/transactions?clientId={clientId}` | List transactions for one client |
| GET | `/api/v1/transactions/agent` | List transactions for authenticated agent (`jwt.sub`) |
| GET | `/api/v1/transactions/{id}` | Get one transaction by ID |
| POST | `/api/v1/transactions` | Create a transaction |
| DELETE | `/api/v1/transactions/{id}` | Delete a transaction |
| DELETE | `/api/v1/transactions/client/{clientId}` | GDPR helper: delete all transactions for a client |
| GET | `/api/v1/transactions/global-view` | Global flow view across one or more client IDs |
| GET | `/api/v1/fraud/pending` | List transactions in `PENDING_REVIEW` (risk desc) |
| POST | `/api/v1/fraud/{id}/flag` | Test endpoint: mark a transaction `PENDING_REVIEW` |
| POST | `/api/v1/fraud/{id}/resolve` | Resolve flagged transaction with agent action |

GDPR helper endpoint notes:
- Accepts optional `X-Erasure-Request-Id` header for idempotent downstream no-op handling.
- Returns `204 No Content`.

### Global View Query Parameters
`GET /api/v1/transactions/global-view`

- `clientId` (required, repeatable): one or more client IDs
- `type` (optional): `D`, `W`, aliases like `DEPOSIT`, `WITHDRAWAL`, `ALL`
- `dateFrom` / `dateTo` (optional): ISO date `yyyy-MM-dd`
- `minAmount` / `maxAmount` (optional): decimal filters
- `limit` (optional): defaults to `500`, max `1500`

### Agent Transactions Endpoint
`GET /api/v1/transactions/agent`

- Requires `Authorization: Bearer <jwt>`
- Uses `jwt.sub` as the agent ID
- Requires `cognito:groups` to include `AGENT`
- Resolves owned client IDs through client-service (`/api/v1/clients`) and returns the aggregated transactions list

### Example Create Request
```json
{
  "clientId": "client-001",
  "type": "D",
  "amount": 500.00,
  "date": "2026-03-25",
  "status": "COMPLETED",
  "country": "SG"
}
```

### Example Fraud Resolve Request
```json
{
  "action": "APPROVE",
  "note": "reviewed by agent"
}
```

Allowed `action` values:
- `APPROVE`
- `BLOCK`
- `SMS_NOTIFY`

## Data Model
Transaction attributes (API + DynamoDB):

- `transactionId` (string)
- `clientId` (string)
- `type` (`D` or `W`)
- `amount` (decimal)
- `date` (`yyyy-MM-dd`)
- `status`:
  - `COMPLETED`, `PENDING`, `FAILED`
  - `APPROVED`, `PENDING_REVIEW`, `REJECTED`
- `timestamp` (epoch millis, string in DynamoDB key)
- `country` (ISO alpha-2, defaults to `SG`)
- `riskScore` (integer, nullable)
- `triggeredSignals` (comma-separated string, nullable)

## DynamoDB Schema
Table name (local): `transactions`

- Partition key: `transaction_id` (String)
- Sort key: `timestamp` (String)
- GSI: `ClientTimeIndex`
  - Partition key: `client_id` (String)
  - Sort key: `timestamp` (String)

The service queries `ClientTimeIndex` for client timelines and fraud baselines.

## Fraud and Ingestion Flow

1. `SftpIngestHandler` (local utility) reads CSV from SFTP and publishes `transaction-for-review` events to EventBridge.
2. `FraudDetectionHandler` consumes event detail, loads client baseline (last 100 tx), and runs:
   - `Z_SCORE`
   - `VELOCITY`
   - `GEO_SHIFT`
3. Handler sets status:
   - `LOW` risk -> `APPROVED`
   - `MEDIUM/HIGH` risk -> `PENDING_REVIEW`
4. Flagged transactions are pushed to `FraudReviewQueue` (SQS).
5. `FraudReviewController` lets agents resolve (`APPROVE`, `BLOCK`, `SMS_NOTIFY`).

## CSV Format
Supported headers for ingestion helper:

`transactionId,clientId,type,amount,date,status,country`

`transactionId` and `country` are optional. If missing:
- `transactionId` is generated as UUID
- `country` defaults to `SG`

See [docs/sample-transactions.csv](docs/sample-transactions.csv).

## Configuration

### Spring Profiles

| Profile | DynamoDB endpoint | Table |
|---------|-------------------|-------|
| `local` | `http://dynamodb-local:8000` | `transactions` |
| `prod` | AWS managed endpoint | `itsa-testing-setup-dev-table-transactions` |

Set via `SPRING_PROFILES_ACTIVE=local` or `prod`.

### Service Environment Variables
- `SPRING_PROFILES_ACTIVE`
- `SQS_QUEUE_URL` (blank = stub logging mode)
- `SQS_ENDPOINT` (set for LocalStack, leave blank for AWS)
- `AWS_REGION`
- `COGNITO_ISSUER_URI` (expected `iss` claim in bearer JWT)
- `COGNITO_JWKS_URI` (JWKS endpoint used to validate JWT signature)
- `COGNITO_AUDIENCE` (expected `aud` claim in bearer JWT)
- `CLIENT_SERVICE_BASE_URL` (base URL of client-service, default `http://localhost:8080`)
- `CLIENT_SERVICE_CLIENTS_PATH` (default `/api/v1/clients`)
- `CLIENT_SERVICE_TIMEOUT_MS` (default `5000`)
- `DYNAMODB_ENDPOINT` (host/protocol only; default `http://dynamodb-local` in local profile)
- `DYNAMODB_PORT` (default `8000`)
- `DYNAMODB_TABLE_NAME` (default `transactions` for local profile)
- `CESIUM_ION_ENABLED`
- `CESIUM_ION_ACCESS_TOKEN`
- `CESIUM_ION_ASSET_ID`
- `CESIUM_ION_API_BASE_URL` (optional override)
- `CESIUM_ION_TIMEOUT_MS` (optional)

Notes:
- `application.yml` loads `transaction/.env` via `spring.config.import`.
- Docker Compose also loads `transaction/.env` via `env_file`.

## Local Fraud API Test Script
The repository includes `test-fraud.ps1` for quick fraud workflow checks.

From `transaction/`:

```powershell
./test-fraud.ps1
```

Note: the script defaults to `http://localhost:8080`. If you use docker-compose mapping (`7001:8080`), update `BASE` in the script to `http://localhost:7001` before running.
