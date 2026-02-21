# CRM Client Service – Product Requirements Document (PRD)

---

# 1. Overview

The **Client Service** is a SOAP-based Spring Boot microservice responsible for managing:

* Client Profiles (CRUD)
* Agent-based ownership enforcement
* Client onboarding workflow
* Verification status lifecycle updates
* Audit logging of CRUD operations
* Message-level security using WS-Security
* Integration with AWS Cognito for authentication (OAuth2 JWT validation)

Authentication is handled by **AWS Cognito**.
This service validates JWT access tokens on every SOAP request.

The system follows:

* Zero Trust security principles
* Role-Based Access Control (RBAC)
* Message-level integrity and encryption of sensitive payload data
* Cloud-native stateless architecture
* Strong data integrity and compliance controls

---

# 2. Architectural Approach

## 2.1 Microservice Architecture Context

The Client Service is designed as part of a **microservice architecture**.

### Service Boundaries

* The Client Service is responsible only for **client-related domain logic**.
* It owns and manages the **Client database schema**.
* It does NOT have direct access to:

  * Account database
  * Transaction database
  * User database

Each microservice must:

* Maintain its own database
* Avoid direct cross-service database access
* Communicate with other services via defined service interfaces (e.g., SOAP APIs)

This ensures:

* Clear domain separation
* Loose coupling
* Independent scalability
* Strong data ownership boundaries

### Data Ownership Principle

* The Client Service owns the **Client table and related client domain data only**.
* Audit events are persisted in a dedicated DynamoDB audit store (NoSQL) owned by Client Service.
* Account and Transaction data are owned by their respective services.
* Any interaction with Account or Transaction data must occur through service-level communication, not direct database queries.

---

## 2.2 Communication Protocol

* The service is exposed as a SOAP Web Service
* Contract-first design using:

  * WSDL
  * XSD schemas
* Operations are defined via SOAP messages (XML)
* All communication occurs over HTTPS

## 2.3 Security Model

This service uses a layered security model:

1. Transport-level security (HTTPS)
2. OAuth2 JWT authentication
3. Role-based authorization
4. WS-Security message-level protection

---

# 3. Security Requirements

## 3.1 OAuth2 Authentication

* JWT tokens are issued by AWS Cognito.
* Every SOAP request must include a valid JWT access token.
* JWT must be provided in SOAP header:

```xml
<soap:Header>
    <auth:Authorization>Bearer <access_token></auth:Authorization>
</soap:Header>
```

The service must validate:

* Token signature
* Token issuer
* Token expiration
* Token audience

### Extracted Claims

* `sub` → Unique User ID (Cognito user ID)
* `cognito:groups` → User roles

---

## 3.2 Role-Based Authorization

### Roles

* `ADMIN`
* `AGENT`

### Authorization Rules

| Role  | Permissions                                                              |
| ----- | ------------------------------------------------------------------------ |
| ADMIN | Get/Update/Delete access to all clients; **cannot create clients**       |
| AGENT | Create clients (ownership set automatically); CRUD only on clients they own |

**CreateClient is restricted to AGENT role only.** Admins cannot create clients.

Ownership rule:

```
client.agent_id = jwt.sub
```

Ownership must be enforced consistently across all client-related operations.

---

## 3.3 WS-Security (Message-Level Security)

The service must implement WS-Security using WSS4J.

Inbound SOAP messages must include:

* Timestamp (prevents replay)
* Digital Signature (ensures integrity)
* XML Encryption for PII and other sensitive data (confidentiality)

Outbound SOAP responses must:

* Include Timestamp
* Be digitally signed
* Encrypt PII and other sensitive data when present

Message-level security ensures:

* Payload integrity
* Authenticity of sender
* Protection across intermediaries
* Non-repudiation capability

---

# 4. Functional Requirements

---

# 4.1 Client Onboarding Workflow

The CreateClient operation must follow a defined onboarding workflow.

### Workflow Steps

1. Receive `CreateClientRequest`.
2. Validate all mandatory fields.
3. Validate business rules.
4. Enforce ownership rule (agent_id derived from JWT for AGENT role).
5. Generate system-assigned unique Client ID.
6. Persist client record in database.
7. Set initial verification status to `PENDING`.
8. Create audit log entry.
9. Return `CreateClientResponse` with generated Client ID.

---

# 4.2 Identity Verification Workflow

Client identity verification is performed by an external AWS Lambda-based verification component.
The Client Service does not perform identity verification itself.

### Verification States

* `PENDING`
* `VERIFIED`
* `REJECTED`

### Verification Process

1. Client is created with `verification_status = PENDING`.
2. External verification Lambda performs identity verification.
3. Lambda (or trusted integration caller) invokes Client Service to update verification status.
4. Client Service validates requested state transition.
5. Client Service persists status update and writes audit log entry.

### Allowed State Transitions

* PENDING → VERIFIED
* PENDING → REJECTED

State regression is not allowed.

---

# 4.3 Client Management Operations

### Relationship

* One Agent → Many Clients
* Each Client belongs to exactly one Agent
* **`agent_id` is required and cannot be null** — every client MUST have a corresponding agent
* `agent_id` is derived from JWT `sub` when an AGENT creates the client
* AGENT users must not supply or override `agent_id`

---

### SOAP Operations

| Operation    | Description                 | Ownership Enforcement                         |
| ------------ | --------------------------- | --------------------------------------------- |
| CreateClient | Create a new client profile | **AGENT only** → agent_id set to jwt.sub; ADMIN not permitted |
| GetClient    | Retrieve client details     | AGENT → only if owns client; ADMIN → all      |
| UpdateClient | Modify client details       | AGENT → only if owns client; ADMIN → all      |
| DeleteClient | Delete client profile       | AGENT → only if owns client; ADMIN → all      |
| UpdateVerificationStatus | Update verification state | Enforce valid transitions only; no regression |

---

### Ownership Enforcement Logic

For role = AGENT:

```
if operation == CreateClient:
    set client.agent_id = jwt.sub  (always; agent_id cannot be null)

if operation in (GetClient, UpdateClient, DeleteClient):
    allow only if client.agent_id == jwt.sub
    otherwise return SOAP Fault (Client.Forbidden)
```

For role = ADMIN:

```
if operation == CreateClient:
    return SOAP Fault (Client.Forbidden) — admins cannot create clients

if operation in (GetClient, UpdateClient, DeleteClient):
    allow access to any client
```

---

# 4.4 Account Management Boundary

Account management is out of scope for Client Service.

* `CreateAccount` and `DeleteAccount` are implemented by the Account Service.
* Client Service must not directly access account database tables.
* Any account interaction must occur through service-to-service integration contracts.

---

# 4.5 Validation and Business Rules

Validation rules in this section must be enforced on both `CreateClient` and `UpdateClient`.

### Field-Level Validation

| Field         | Validation Rule                      | Business Rule                       |
| ------------- | ------------------------------------ | ----------------------------------- |
| First Name    | Required, 2–50 alphabetic characters | Must not contain numbers or symbols |
| Last Name     | Required, 2–50 alphabetic characters | Must not contain numbers or symbols |
| Date of Birth | Required, valid past date            | Age must be between 18 and 100      |
| Gender        | Must be: Male, Female, Non-binary, prefer not to say | N/A |
| Email         | Valid email format                   | Must be unique                      |
| Phone Number  | 10–15 digits                         | Must be unique                      |
| Address       | 5–100 characters                     | N/A                                 |
| Postal Code   | Valid format                         | Must match country                  |

---

# 4.6 Logging (Audit Trail)

On every:

* Create
* Update
* Delete
* Verification status change

A log record must be created.

### Audit Log Flow

1. **Client Service** sends an audit message (JSON) to **SQS**.
2. **SQS** delivers the message to a **Lambda logging service**.
3. **Lambda** writes the log record to **DynamoDB**.

The Client Service does not write directly to DynamoDB; it publishes to SQS only.

### Log Fields

* CRUD Type
* Attribute Name (if applicable)
* Before Value
* After Value
* Agent ID
* Client ID
* ISO 8601 Timestamp

Audit logs must not be deleted.
Audit logs are ultimately stored in DynamoDB (NoSQL) by the Lambda logging service.

---

# 5. Data Model

## 5.1 Agent

Agent data is not owned by Client Service.

* `agent_id` is stored on client records as ownership metadata.
* Full agent profile lifecycle is managed by a separate identity/user service.

---

## 5.2 Client

* client_id (PK)
* agent_id (NOT NULL; owner reference from JWT `sub`; no cross-service FK) — every client MUST have a corresponding agent
* verification_status
* first_name
* last_name
* date_of_birth
* gender — one of: Male, Female, Non-binary, prefer not to say
* email
* phone
* address
* city
* state
* country
* postal_code

---

## 5.3 Verification Status

* verification_status values: `PENDING`, `VERIFIED`, `REJECTED`
* Initial value on create: `PENDING`
* Allowed transitions:
  * `PENDING -> VERIFIED`
  * `PENDING -> REJECTED`
* State regression is not allowed

---

## 5.4 Log

* **Client Service** publishes log messages to SQS (JSON payload).
* **Lambda logging service** consumes from SQS and writes to DynamoDB table (e.g., `client_audit_log`).
* DynamoDB partition key: client-based key
* DynamoDB sort key: timestamp/event key
* Attributes include:
  * crud_type
  * attribute_name
  * before_value
  * after_value
  * agent_id
  * client_id
  * timestamp

---

# 6. Non-Functional Requirements

## 6.1 Security

* HTTPS enforced
* JWT validated on every request
* WS-Security Signature & Timestamp required
* XML encryption required for PII and other sensitive payload data
* No sensitive data stored in logs
* Least privilege access

---

## 6.2 Scalability

* Stateless SOAP service
* Horizontal scaling supported
* Database connection pooling
* Optional distributed caching for read operations (e.g., GetClient)
* Cache invalidation required on update/delete

---

## 6.3 Availability

* Multi-AZ deployment
* Database replication enabled
* Health check endpoints provided

---

## 6.4 Maintainability

* Clean layered architecture:

  * Endpoint
  * Service
  * Repository
  * DTO
  * Entity
  * Config
* Centralized SOAP Fault handling

---

## 6.5 Consistency

* Strong consistency for write operations
* ACID compliance
* Verification state transitions enforced without regression

---

# 7. Architecture Overview

### Authentication & Authorization Flow

1. User logs in via Cognito
2. Cognito issues JWT
3. Client includes JWT in SOAP header
4. Service validates JWT
5. WS-Security validates message integrity
6. Service enforces RBAC and ownership
7. Business logic executed
8. Audit log recorded

---

# 8. SOAP Fault Behaviour

The service must return SOAP Fault when:

| Condition                      | Fault Code             |
| ------------------------------ | ---------------------- |
| Missing or invalid JWT         | Client.Unauthorized    |
| Role not permitted             | Client.Forbidden       |
| Ownership violation            | Client.Forbidden       |
| Client not found               | Client.NotFound        |
| Validation failure             | Client.ValidationError |
| WS-Security validation failure | Client.SecurityError   |
| Internal error                 | Server.InternalError   |

All faults must:

* Provide meaningful error message
* Avoid exposing internal system details

---

# 9. Future Enhancements

* Mutual certificate authentication
* Replay detection via nonce
* Multi-tenant data segregation
* Redis caching layer
* CI/CD automation
* Docker containerization

---

# 10. Acceptance Criteria

* All SOAP requests must include valid JWT
* WS-Security headers must be validated
* PII and sensitive payload data must be encrypted at message level
* Agents cannot access other agents’ clients
* **Only agents can create clients; admins cannot create clients**
* Admins can get/update/delete all clients
* **Every client must have a non-null agent_id**
* CreateClient sets verification status to `PENDING`
* Verification status updates enforce allowed transitions only (no regression)
* Verification execution is delegated to external Lambda integration
* Validation rules applied consistently
* All CRUD operations generate audit logs
* Service is stateless and horizontally scalable
