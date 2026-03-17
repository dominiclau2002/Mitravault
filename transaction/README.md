# Transaction Microservice — Scrooge Global Bank CRM

## Overview
Spring Boot 3.x REST microservice for managing bank transactions.
Runs in Docker with DynamoDB Local for local development.
Designed to deploy as an ECS on Fargate container on AWS in production.

---

## Tech Stack
- Java 17, Spring Boot 3.2.5
- AWS SDK v2 (DynamoDbClient)
- Lombok
- Docker + Docker Compose
- DynamoDB Local (local dev) / AWS DynamoDB (prod)


---

## Running Locally

```bash
docker-compose up --build
```

This starts:
- `dynamodb-local` — DynamoDB Local on port 8000
- `dynamodb-init` — creates the `transactions` table + GSI on startup
- `transaction-service` — Spring Boot app on port 8080

To stop:
```bash
docker-compose down
```

---

## API Endpoints

Base URL: `http://localhost:8080`

| Method | Endpoint | Description |
|--------|----------|-------------|
| GET | `/api/transactions?clientId={clientId}` | List all transactions for a client |
| GET | `/api/transactions/{id}` | Get a single transaction by ID |
| POST | `/api/transactions` | Create a new transaction |
| DELETE | `/api/transactions/{id}` | Delete a transaction |


---

## DynamoDB Table Design

**Table name:** `transactions`

| Key | Attribute | Type |
|-----|-----------|------|
| Partition key | `id` | String (UUID) |

**GSI:** `clientId-index`
- Partition key: `clientId` (String)
- Projection: ALL
- Enables efficient query of all transactions by client without a full scan

---

## Transaction record & CSV ingestion format

A transaction record matches the `Transaction` model:

| Field      | Type     | Description |
|-----------|----------|-------------|
| `id`      | String   | Unique transaction ID (partition key) |
| `clientId`| String   | Client identifier |
| `type`    | D or W   | Deposit or Withdrawal |
| `amount`  | Decimal  | Transaction amount |
| `date`    | LocalDate| Date (ISO: `yyyy-MM-dd`) |
| `status`  | String   | `COMPLETED`, `PENDING`, or `FAILED` |

For CSV ingestion (SFTP/Lambda), the file must have a header row with columns:  
`transactionId`, `clientId`, `type`, `amount`, `date`, `status`.  
`transactionId` is optional (a UUID is generated if missing). See `docs/sample-transactions.csv` for an example.

---

## Spring Profiles

| Profile | DynamoDB Endpoint | Credentials |
|---------|-------------------|-------------|
| `local` | `http://dynamodb-local:8000` | Dummy static (local only) |
| `prod` | AWS regional endpoint | IAM role via `DefaultCredentialsProvider` |

Set via environment variable: `SPRING_PROFILES_ACTIVE=local` or `prod`

---

## S3 Ingestion (Stub)

`S3IngestHandler.java` is a Lambda handler skeleton for EventBridge-triggered ingestion
of transaction logs from S3. The handler receives the S3 event, logs the bucket and key,
and has TODO markers for the actual fetch + parse + save logic.

In prod, an EventBridge rule on `aws.s3` / `Object Created` triggers this Lambda.
Terraform is responsible for provisioning the Lambda, EventBridge rule, and S3 bucket.

---

## Notes for Production (Terraform)
When provisioning real AWS infrastructure, ensure:
1. DynamoDB table `transactions` is created with the `clientId-index` GSI
2. ECS task role has `dynamodb:PutItem`, `dynamodb:GetItem`, `dynamodb:Query`, `dynamodb:DeleteItem` on the table
3. Lambda role has `s3:GetObject` on the transaction logs bucket
4. `SPRING_PROFILES_ACTIVE` is set to `prod` in the ECS task definition

