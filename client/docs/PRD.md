# CRM Client Service – Product Requirements Document (PRD)

---

# 1. Overview

The **Client Service** is a REST-based Spring Boot microservice responsible for managing:

* Client Profiles (CRUD)
* Agent-based ownership enforcement
* Client onboarding workflow
* Verification status lifecycle updates
* logging of CRUD operations
* Integration with AWS Cognito for authentication (OAuth2 JWT validation)

Authentication is handled by **AWS Cognito**.
This service validates JWT access tokens on every API request.

The system follows:

* Zero Trust security principles
* Role-Based Access Control (RBAC)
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
* Communicate with other services via defined service interfaces (e.g., REST APIs and async SQS events)

This ensures:

* Clear domain separation
* Loose coupling
* Independent scalability
* Strong data ownership boundaries

### Data Ownership Principle

* The Client Service owns the **Client table and related client domain data only**.
* Logs events are persisted in a dedicated DynamoDB Logs store (NoSQL) owned by Client Service.
* Account and Transaction data are owned by their respective services.
* Any interaction with Account or Transaction data must occur through service-level communication, not direct database queries.

---

## 2.2 Communication Protocol

* The service is exposed as REST APIs over HTTPS.
* JSON is the primary request/response format.
* API contracts are versioned by path (for example, /api/v1).
* User Service integration for disabled-agent reassignment is asynchronous via SQS events.

## 2.3 Security Model

This service uses a layered security model:

1. Transport-level security (HTTPS/TLS)
2. OAuth2 JWT authentication
3. Role-based authorization
4. Service-to-service trust for asynchronous integration events

---

# 3. Security Requirements

## 3.1 OAuth2 Authentication

* JWT tokens are issued by AWS Cognito.
* Every API request must include a valid JWT access token.
* JWT must be provided in HTTP `Authorization` header:

```http
Authorization: Bearer <access_token>
```

The service must validate:

* Token signature
* Token issuer
* Token expiration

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
| ADMIN | No direct client-domain operations; manages users/agents in User Service only |
| AGENT | Create clients (ownership set automatically); CRUD only on clients they own |

**CreateClient is restricted to AGENT role only.** Admins cannot perform client-domain operations.

Ownership rule:

```
client.agent_id = jwt.sub
```

Ownership must be enforced consistently across all client-related operations.

---

## 3.3 Inter-Service Security for Reassignment Events

Disabled-agent reassignment is triggered asynchronously by User Service through SQS.

Requirements:

* Only trusted User Service integration can publish reassignment events.
* Events must include source_event_id for idempotency.
* Client Service must ignore duplicate/replayed events based on source_event_id.
* Human ADMIN identities must not invoke client-domain operations directly.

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
8. Create log entry.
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
5. Client Service persists status update and writes log entry.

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

### API Operations

| Operation    | Description                 | Ownership Enforcement                         |
| ------------ | --------------------------- | --------------------------------------------- |
| CreateClient | Create a new client profile | **AGENT only** -> agent_id set to jwt.sub |
| ListMyClients | Retrieve all clients owned by caller | AGENT -> only clients where `client.agent_id == jwt.sub` |
| GetClient    | Retrieve client details     | AGENT -> only if owns client |
| UpdateClient | Modify client details       | AGENT -> only if owns client |
| DeleteClient | Delete client profile       | AGENT -> only if owns client |
| UpdateVerificationStatus | Update verification state | Enforce valid transitions only; no regression |
| ReassignClientsForDisabledAgent | Move clients from disabled agent to replacement agent | Triggered asynchronously by User Service SQS event |

---

### Ownership Enforcement Logic

For role = AGENT:

```
if operation == CreateClient:
    set client.agent_id = jwt.sub  (always; agent_id cannot be null)

if operation in (ListMyClients, GetClient, UpdateClient, DeleteClient):
    allow only if client.agent_id == jwt.sub
    otherwise return HTTP 403 Forbidden
```

For role = ADMIN:

```
if operation in (CreateClient, GetClient, UpdateClient, DeleteClient, UpdateVerificationStatus):
    return HTTP 403 Forbidden - admins cannot perform client-domain operations
```

For User Service integration:

```
User Service publishes reassignment event to SQS.
Client Service consumes and executes reassignment.
No direct user/admin API call is used for reassignment execution.
```

---

### Disabled Agent Reassignment Workflow

When an agent is disabled, clients must be reassigned to another active agent.

1. Admin disables agent in **User Service**.
2. User Service validates replacement target agent is active and eligible.
3. User Service publishes reassignment event to SQS with `source_event_id` and admin context.
4. Client Service consumes the event and updates ownership (`client.agent_id`) from disabled agent to replacement agent.
5. Client Service records ownership history in `client_agent_assignment_history`.
6. Client Service writes reassignment log events including admin initiation context and per-client ownership change.

Rules:

* Reassignment is executed only from trusted User Service SQS events.
* Human `ADMIN` tokens must not call client-domain operations directly.
* User Service must not update Client Service database directly.
* Event processing must be idempotent by `source_event_id`.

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
| Postal Code   | Required, valid postal code format, minimum 4 characters, maximum 10 characters | Must match country postal code format |

---

# 4.6 Logging (Audit Trail)

On every:

* Create
* Update
* Delete
* Verification status change

A log record must be created.

### Log Flow

1. **Client Service** sends a Logs message (JSON) to **SQS**.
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
* Changed By (admin user or system identity)
* Change Reason (e.g., `agent_disabled`, `manual_transfer`, `client_request`)
* Source Event ID (idempotency and traceability)
* ISO 8601 Timestamp

For disabled-agent reassignment, logging must include:

* Initiation log (admin requested reassignment for source agent)
* Per-client assignment change log (`fromAgentId` -> `toAgentId`)

Logs must not be deleted.
Logs are ultimately stored in DynamoDB (NoSQL) by the Lambda logging service.

---

# 5. Data Model

## 5.1 Agent

Agent data is not owned by Client Service.

* `agent_id` is stored on client records as ownership metadata.
* Full agent profile lifecycle is managed by a separate identity/user service.
* Agent disable events are handled by User Service, which triggers Client Service reassignment to an active replacement agent.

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
* **Lambda logging service** consumes from SQS and writes to DynamoDB table (e.g., `client_logs`).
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

## 5.5 Client Agent Assignment History

Client Service must persist historical ownership in table `client_agent_assignment_history`.

* `id` (PK)
* `client_id` (FK to local `client.client_id`)
* `agent_id` (owner identifier from User Service; no cross-service FK)
* `start_at` (timestamp, not null)
* `end_at` (timestamp, null means current assignment)
* `change_reason` (enum/text: `agent_disabled`, `manual_transfer`, `client_request`, etc.)
* `changed_by` (admin user id/email or system identity)
* `note` (optional)
* `source_event_id` (required for idempotency in event-driven processing)

Constraints and behavior:

* `agent_id` must not have a database foreign key to User Service tables.
* For each client, only one row may have `end_at IS NULL`.
* On reassignment, close previous row (`end_at = now`) and insert a new current row.

---

# 6. Non-Functional Requirements

## 6.1 Security

* HTTPS enforced
* JWT validated on every request
* HTTP bearer authentication and authorization are required
* Sensitive data is protected via transport security (HTTPS/TLS) and least-privilege access controls
* No sensitive data stored in logs
* Least privilege access

---

## 6.2 Scalability

* Stateless REST service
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
* Centralized HTTP exception handling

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
3. Client includes JWT in HTTP Authorization header
4. Service validates JWT
5. Service enforces RBAC and ownership
6. Business logic executed
7. Log recorded
8. For disabled-agent reassignment, User Service publishes SQS event and Client Service processes it asynchronously

---

# 8. HTTP Error Behaviour

The service must return HTTP error responses when:

| Condition                      | HTTP Status | Error Code              |
| ------------------------------ | ----------- | ----------------------- |
| Missing or invalid JWT         | 401         | `UNAUTHORIZED`        |
| Role not permitted             | 403         | `FORBIDDEN`           |
| Ownership violation            | 403         | `FORBIDDEN`           |
| Client not found               | 404         | `NOT_FOUND`           |
| Validation failure             | 400         | `VALIDATION_ERROR`    |
| Internal error                 | 500         | `INTERNAL_SERVER_ERROR` |

All errors must:

* Provide meaningful error message
* Avoid exposing internal system details

# 9. Future Enhancements

* Mutual certificate authentication
* Replay detection via nonce
* Multi-tenant data segregation
* Redis caching layer
* CI/CD automation
* Docker containerization

---

# 10. Acceptance Criteria

* All API requests must include valid JWT
* HTTP Authorization bearer token must be validated
* PII and sensitive payload data must be protected in transit via HTTPS/TLS
* Agents cannot access other agents’ clients
* **Only agents can create clients; admins cannot perform client-domain operations**
* Disabled-agent client reassignment is triggered by User Service and executed asynchronously by Client Service via SQS
* Reassignment processing is idempotent by `source_event_id`
* Reassignment updates `client_agent_assignment_history` with reason and changed-by context
* **Every client must have a non-null agent_id**
* CreateClient sets verification status to `PENDING`
* Verification status updates enforce allowed transitions only (no regression)
* Verification execution is delegated to external Lambda integration
* Validation rules applied consistently
* All CRUD operations generate logs
* Service is stateless and horizontally scalable

