# CRM Architecture Flows

## Feature 1: Authentication & Authorization

### Flow
```
React → CloudFront (WAF/Lambda@Edge) → ALB → Backend ECS Fargate → Cognito
```

### Explanation
The React frontend authenticates users against Amazon Cognito (OAuth2/OIDC). After successful login, Cognito issues JWT tokens (access/id tokens). The frontend includes the access token on every subsequent API call to the backend via the ALB. The backend ECS service validates the JWT on each request (signature via Cognito JWKS, issuer/audience, expiry) and enforces role-based access using Cognito group/claim information (`admin` vs `agent`).

### Role
Provides Zero Trust security where every API request is authenticated and authorized using Cognito-issued JWTs. Credentials are not validated against a User DynamoDB table, and the backend does not issue self-signed JWTs unless explicitly implemented (the current architecture indicates Cognito is the token issuer).

---

## Feature 2: Client Profile Management

### Flow
```
React → CloudFront (WAF/Lambda@Edge) → ALB → Backend ECS Fargate → Aurora RDS (Clients + Accounts)
                                                                   → S3 (Verification Docs)
```

### Explanation
Client and Account APIs are served by the backend ECS service(s) and persisted in Aurora RDS (relational, ACID) to maintain strong consistency and referential integrity (one client to many accounts). For verification, NRIC documents are uploaded and stored in S3 (encrypted), and verification processing updates the client's verification status in Aurora. After successful database writes, the backend emits SQS messages to trigger Feature 3 audit logging asynchronously.

### Role
Handles complete CRUD operations for client profiles and accounts using a relational system of record (Aurora). The earlier "Account ECS → DynamoDB Accounts table" split is outdated unless the current implementation truly stores accounts in DynamoDB (the architecture diagram shows Aurora as the primary DB for core entities).

---

## Feature 3: Logging of Agent Interactions

### Flow
```
Feature 2 Backend ECS → SQS Logging Queue → Logging Lambda → Log DynamoDB
```

### Explanation
Logging is decoupled from the request path. After Feature 2 operations complete, the backend pushes an audit event to SQS. A Lambda consumer writes audit records into Log DynamoDB. This keeps client/account APIs fast and makes logging resilient under bursts (Lambda scales with queue depth). Batch writes can be used for efficiency; only state specific batch sizes if reflected in code/config.

### Role
Creates a complete audit trail capturing CRUD type, before/after values, agent ID, client ID, and timestamp. Note: SQS provides at-least-once delivery — if "guaranteed delivery" is claimed, phrase it as "durable, at-least-once delivery" unless idempotency/deduplication is implemented.

---

## Feature 4: Bank Account Transactions Management

### Flow
```
EventBridge → SFTP Fetch Lambda → Transaction Store (DynamoDB)
                                → CloudWatch (job logs/metrics)
```

### Explanation
The external SFTP server simulates a mainframe dropping transaction log files (e.g., CSV). EventBridge triggers the SFTP Fetch Lambda on a schedule. The Lambda fetches and parses the files, then upserts transactions into the transaction datastore (DynamoDB per architecture diagram). If reconciliation/dedup checks are implemented, describe them as idempotency controls (e.g., transaction ID dedupe, file markers, conditional writes). Only mention a "GSI reconciliation query" if the DynamoDB design actually includes a GSI used for that purpose.

### Role
Securely imports external bank transaction files into the CRM's transaction dataset for agent visibility. Avoid calling it an accounting "ledger" unless ledger semantics are explicitly implemented.

---

## Feature 5: Intelligent Anomaly Detection

### Flow
```
SFTP Fetch Lambda (Feature 4) → Fraud/Anomaly Detection → SQS Fraud Notification Queue (flagged)
                                                        → Notification Lambda → SES Email
```

### Explanation
During ingestion, the fraud/anomaly detection step evaluates transactions and tags suspicious ones as "flagged". Flagged transactions are routed to an SQS fraud notification queue; a Notification Lambda consumes these events and sends internal alerts via SES to agents/admins for review. Do not claim a "Review Queue gating approval before writing to DynamoDB" unless the implementation truly blocks flagged records from being stored and provides an agent approve workflow in the UI. The current diagram primarily shows "flagged → notify", not a full approval workflow.

### Role
Provides intelligent risk alerting with human review before any external/client-facing action. If the implementation only sends notifications (no approve/block UI), describe it as "human review of alerts" rather than "human-in-the-loop approval to join the DB".
