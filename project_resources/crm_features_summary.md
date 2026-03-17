# CRM Features Summary

## Feature 1: CRM User Management

### Purpose
Securely manage admin and agent access to the CRM system with strict role-based authorization. Admins handle CRM account administration (root admin protected); agents can only access their own clients. Enforces Zero Trust by validating authentication and authorization on every API request.

### Technical Requirements
- **Roles:** Two roles: `admin`, `agent` (implemented as Cognito groups/claims; enforced server-side on every request).
- **APIs:**
  - `POST /api/auth` — login via OAuth2/OIDC
  - Reset Password — via Cognito flow
  - Admin user lifecycle (create/disable/update) performed through Cognito admin operations; backend exposes admin-only endpoints only if implemented. Do not claim generic `POST /api/users` unless it exists.
- **Auth:** OAuth 2.0 + JWT tokens validated on every backend call (ALB → ECS). Token verification includes signature, issuer/audience, expiry, and role/claims checks. No trust placed in the frontend.
- **Passwords:** Not stored in the CRM database. Password hashing/storage and reset flows handled by Cognito. MFA is optional/good-to-have (only claim "enabled" if configured and tested).
- **Users table:** User identity stored in Cognito. Any additional profile fields (first/last name, role mapping, status) stored only if a separate user profile store is implemented; otherwise remove the "Users table" claim.

---

## Feature 2: Client Profile Management

### Definitions
- **Client** — the person (name, DOB, email, address).
- **Account** — the bank account a client owns (savings/checking/business, status, etc.).
- One Client can have multiple Accounts. Client is created first.

### Purpose
Handle full client onboarding and lifecycle (create, verify, update, get, delete client profiles; create/delete accounts) with strict validation for banking compliance. All client/account CRUD and reads are audit-logged (Feature 3). Verification documents are stored securely and verification status is updated accordingly.

### Technical Requirements
- **Client APIs:**
  - `POST /api/clients` — create with auto Client ID
  - `POST /api/clients/{clientId}/verify` — NRIC document upload + verification
  - `PUT /api/clients/{clientId}` — update
  - `GET /api/clients/{clientId}`
  - `DELETE /api/clients/{clientId}`
- **Account APIs:**
  - `POST /api/accounts` — create with auto Account ID
  - `DELETE /api/accounts/{accountId}`
- **Data store:** Client and Account stored in a relational database (Aurora RDS) to support ACID constraints and referential integrity (Client 1-to-many Accounts).
- **Validation:** Rules follow Appendix 2 (unique email/phone, age 18–100, required fields, format checks). Enforce uniqueness and constraints at the database layer (unique indexes) in addition to API validation.
- **Verification docs:** Uploaded/stored in S3 (encrypted). Verification processing handled by backend/Lambda and updates client verification status in the primary datastore. Do not claim "document validation against provided info" unless implemented beyond basic checks (e.g., file presence/format).
- **Security:** Encryption in transit (TLS) and at rest (RDS/S3). Every API call triggers Feature 3 logging (including GET/read).

---

## Feature 3: Logging of Agent Interactions and Client Communications

### Purpose
Create a complete, tamper-evident audit trail for agent/admin actions on client/account data (including reads) to support compliance and investigations. Logging is designed to be reliable under load and to avoid leaking PII in operational logs.

### Technical Requirements
- **Trigger:** Logs triggered by every Feature 2 API (create/update/get/delete client/account). Enforced in the backend, not by frontend behavior.
- **Pipeline:** Asynchronous — backend emits log events to SQS; a consumer Lambda writes audit records into a dedicated Log store (DynamoDB). Do not claim synchronous "internal log CRUD APIs" unless they exist and are used.
- **Logs schema (Appendix 2):**
  - CRUD type
  - Attribute name(s) — for update: store attribute name; for create/read/delete: store clientId reference per your design
  - Before value
  - After value
  - Agent ID
  - Client ID
  - ISO 8601 timestamp
- **Client communications:** Outbound emails sent via AWS SES. Only claim "Create Communication / Get Status APIs" if implemented; otherwise describe email as an internal service action that is also audit-logged (event, recipient type, template ID) without storing sensitive content.
- **Performance:** Logging must not add significant latency (queue write only). System supports at least 100 concurrent agents; frontend requests target <5 seconds end-to-end latency.

---

## Feature 4: Bank Account Transactions Management

### Purpose
Ingest bank transaction logs from an external SFTP server into the CRM so agents can view transaction history for their clients. Simulates integration with a core banking system via scheduled batch ingestion.

### Technical Requirements
- **SFTP:** Mock SFTP server is provided and hosts dummy transaction log files (format must match what your fetcher expects; CSV/JSON is acceptable).
- **Ingestion:** Scheduled via EventBridge and executed by an SFTP fetcher Lambda. The fetcher parses files and upserts transactions into the CRM transaction store.
- **Transactions store:** DynamoDB per architecture diagram. Do not claim a relational "Transactions table" if not stored in Aurora.
- **Transactions schema (Appendix 2):**
  - ID
  - Client ID
  - Type (D/W)
  - Amount
  - Date
  - Status (Completed / Pending / Failed)
- **Audit:** Do not claim "No logging required". At minimum, ingestion outcomes (job start/end, file processed, counts, failures) are operationally logged/monitored via CloudWatch. If agent-facing "system ingested transactions" events are also audit-logged, state it explicitly.

---

## Feature 5: Intelligent Anomaly Detection and Proactive Risk Alerting

### Purpose
Detect suspicious transactions during ingestion and surface them for human review. Suspicious transactions are tagged as "flagged" and routed to agents/admins for follow-up, improving risk visibility without auto-taking irreversible actions.

### Technical Requirements
- **Pipeline:** EventBridge schedules SFTP fetch → processing includes fraud/anomaly detection → normal transactions written to transaction store; suspicious transactions tagged "flagged".
- **Flagged flow:** Flagged transactions published to an SQS Fraud Notification queue. A Notification Lambda consumes messages and sends alerts via SES (email) to internal users (agents/admins). Do not claim SNS SMS, "approve/block", or "preventing bad data in ledger" unless implemented end-to-end.
- **Detection logic:** Only list rules/ML methods actually implemented. If rule-based/simple thresholds, state that explicitly. Do not claim z-score/geo-velocity/GSI-last-100 unless the code and data model support it.
- **Human-in-the-loop:** Alerts are informational and require a user to review before any external/client-facing action. Do not claim automated client notifications unless an explicit confirmation step exists.
- **Observability:** CloudWatch metrics/logs/alarms for ingestion failures, queue depth, and notification errors. Explainability provided by including the detection reason (rule triggered) in the flagged record/alert.
