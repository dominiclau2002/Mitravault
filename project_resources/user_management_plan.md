# Feature 1: User Management — Implementation Plan

> Note: ROOT_ADMIN can create/promote/demote ADMINs. ADMIN can create AGENTs only — not another ADMIN or ROOT_ADMIN. Only ROOT_ADMIN can promote a user to ADMIN.

---

## What this feature covers

CRM staff management — creating, updating, disabling, and reading agent/admin accounts.

- Identity (auth, password, roles) is owned by **Cognito**
- Profile data (name, role, status) is stored in **DynamoDB**
- Every request is authenticated via OAuth 2.0 and authorized via Zero Trust
- Security relies on properly configured HTTPS + JWT (no WS-Security needed)

---

## Architecture Decision

```
API Gateway → User Lambda (Python + FastAPI) → Cognito (identity ops)
                                              → User DynamoDB (profile data)
```

**Runtime:** Python 3.12 Lambda
**Protocol:** REST (JSON over HTTPS)
**Framework:** FastAPI + `mangum` (mangum wraps FastAPI's ASGI app for Lambda)
**Security:** HTTPS enforced at API Gateway + OAuth 2.0 JWT validated on every request
**Why REST over SOAP:** Natural fit for Lambda + API Gateway. Simpler to build and test. No XML overhead.
**Why FastAPI:** Lightweight, fast cold starts, auto-generates OpenAPI docs, built-in request validation.
**Why Lambda over ECS:** Low-frequency admin ops. Cost-effective. Matches architecture diagram.

---

## Roles

Three roles exist in this system. They come from the project requirements:

| Role         | Who                       | What they can do                                                                                                                                                                               |
| ------------ | ------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `AGENT`      | Frontline CRM staff       | View and manage only their own assigned clients                                                                                                                                                |
| `ADMIN`      | Supervisors/managers      | View all clients, manage all client data, manage agent accounts                                                                                                                                |
| `ROOT_ADMIN` | Super admin (one account) | Everything ADMIN can do + create/delete/demote other admins. Exists to prevent lockout — without a protected root admin, admins could delete each other and leave the system with zero admins. |

Roles are stored in **two places** so they stay in sync:

1. **Cognito groups** (`AGENT`, `ADMIN`, `ROOT_ADMIN`) — controls what is encoded in the JWT token
2. **DynamoDB `role` field** — used for display and business logic within the service

When you create a user, you write to both. When you check permissions, you read from the JWT (Cognito).

---

## Security Requirements

### 1. OAuth 2.0 (required)

**What OAuth 2.0 is:** An industry-standard authorization protocol. Instead of sending a username and password on every request, the user logs in once and gets a short-lived token (JWT). Every subsequent request carries that token. The server verifies the token without needing to look up credentials in a database each time.

Every request must carry a valid OAuth 2.0 access token issued by Cognito.

Flow:

```
Admin logs into CRM frontend
        │
        ▼
Cognito authenticates credentials + checks MFA code
        │
        ▼
Cognito issues an OAuth 2.0 access token (a signed JWT string)
        │
        ▼
Frontend sends every API request with the token:
GET /users
Authorization: Bearer eyJhbGciOiJSUzI1NiJ9...
        │
        ▼
Lambda validates the token before executing any operation
```

### 2. JWT Validation (implemented in `jwt_validator.py`)

**What a JWT is:** JSON Web Token — a compact, URL-safe string with three parts separated by dots: `header.payload.signature`. The payload contains claims (facts about the user). The signature proves the token was issued by a trusted source (Cognito) and has not been tampered with.

**What `python-jose[cryptography]` is:** A Python library that handles all JWT operations. `[cryptography]` installs the cryptography backend needed for RSA signature operations (RS256). Without this library, you would have to manually implement signature verification — complex and error-prone.

Every Lambda invocation runs these steps in order before any business logic:

| Step                                                | What it does                                                                                                                                                                                    | Why it matters                                                                                                 |
| --------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------- |
| 1. Extract Bearer token from `Authorization` header | Parses `Authorization: Bearer <token>` and extracts just the token string                                                                                                                       | The token is how the caller proves who they are                                                                |
| 2. Fetch public key from Cognito JWKS endpoint      | JWKS = JSON Web Key Set. Cognito publishes its public keys at a well-known URL (`/.well-known/jwks.json`). We fetch the key that matches the token's `kid` (key ID) header.                     | We need Cognito's public key to verify the signature. We never have Cognito's private key — only Cognito does. |
| 3. Verify token signature (RS256)                   | RS256 = RSA + SHA-256. Cognito signed the token with its private key. We verify it with the public key. If the signature is wrong, the token was forged or tampered with.                       | Proves the token was genuinely issued by our Cognito, not by an attacker                                       |
| 4. Verify issuer (`iss` claim)                      | The JWT contains `iss` = the Cognito User Pool URL (e.g. `https://cognito-idp.ap-southeast-1.amazonaws.com/us-east-1_xxx`). We check this matches our pool.                                     | Prevents tokens from a different Cognito pool (or a fake one) from being accepted                              |
| 5. Verify audience (`aud` claim)                    | The JWT contains `aud` = the intended service. We check this matches our service identifier.                                                                                                    | Prevents token reuse — a token issued for the client-service cannot be used to call the user-service           |
| 6. Verify expiry (`exp` claim)                      | The JWT contains `exp` = Unix timestamp when it expires. We check the current time is before `exp`.                                                                                             | Limits damage if a token is stolen — it stops working after ~1 hour                                            |
| 7. Extract claims                                   | Pull `sub` (the user's unique Cognito UUID → userId) and `cognito:groups` (the Cognito groups the user belongs to → role). `cognito:groups` is a Cognito-specific claim AWS adds automatically. | These are the identity facts we use for role enforcement                                                       |
| 8. Return 401 if any check fails                    | 401 Unauthorized. Reject the request before any business logic runs.                                                                                                                            | Zero Trust — invalid token = no access, no exceptions                                                          |

### 3. Properly Configured HTTPS (required)

| Layer            | Configuration                                                                                  |
| ---------------- | ---------------------------------------------------------------------------------------------- |
| API Gateway      | HTTPS only — HTTP requests rejected at the gateway                                             |
| TLS version      | TLS 1.2 minimum enforced at API Gateway                                                        |
| CORS             | `Access-Control-Allow-Origin` restricted to frontend domain only                               |
| Security headers | `Strict-Transport-Security`, `X-Content-Type-Options`, `X-Frame-Options` added via API Gateway |
| Token in transit | Bearer token only ever sent over HTTPS                                                         |

### 4. Zero Trust (required)

No request is trusted regardless of where it comes from. JWT validation (all 8 steps above) runs on every single Lambda invocation before any business logic. Role enforcement also applies per endpoint — a valid token with the wrong role is rejected with 403.

### 5. MFA — TOTP (required)

**What TOTP is:** Time-based One-Time Password. An algorithm (RFC 6238) that generates a 6-digit code from a shared secret + the current time. The code changes every 30 seconds.

**How setup works (first login only):**

1. Admin creates user via `POST /users` → Cognito creates the account
2. New user logs in with their temporary password
3. Cognito shows a QR code in the browser — nothing is sent via email or SMS
4. User opens an authenticator app (Google Authenticator, Authy, Microsoft Authenticator) and scans the QR code
5. The app stores a shared secret and starts generating 6-digit codes
6. User enters the current 6-digit code to confirm setup
7. From now on, every login requires: password + current 6-digit code from the app

**How it works on subsequent logins:**

1. User enters password → Cognito prompts for TOTP code
2. User opens authenticator app, reads the current 6-digit code
3. User enters code → Cognito verifies it → issues JWT access token
4. If code is wrong or expired → no token issued → no access to any service

**Lambda has no MFA logic.** Cognito enforces it at token issuance. A user who hasn't completed MFA setup cannot get a valid JWT, and without a valid JWT, the Lambda rejects the request at step 1 of validation.

Cognito User Pool config: `MFAConfiguration: ON`, `SoftwareTokenMfaConfiguration: Enabled`.

> **Local dev:** cognito-simulator and moto(python lib used for mocking aws services in test) bypass MFA (expected — they are for logic testing only, not security testing). MFA must be verified against real AWS Cognito before final deployment.

### 6. Password Storage (required)

Passwords are **never stored, handled, or seen** by this service or DynamoDB:

- `AdminCreateUser` sends a temporary password to Cognito — Cognito hashes and stores it internally (SRP + bcrypt)
- Password reset is entirely handled by Cognito via `AdminResetUserPassword`
- The Lambda never receives, logs, or persists any password at any point
- This satisfies the secure password storage requirement without any custom implementation

---

## DynamoDB Table Design

**Table name:** `users`

| Attribute     | Type   | Notes                                                                                     |
| ------------- | ------ | ----------------------------------------------------------------------------------------- |
| `userId` (PK) | String | Cognito `sub` (UUID) — auto-generated by Cognito on user creation                         |
| `email`       | String | GSI for point lookup by email                                                             |
| `firstName`   | String |                                                                                           |
| `lastName`    | String |                                                                                           |
| `role`        | String | `ROOT_ADMIN`, `ADMIN`, or `AGENT`                                                         |
| `status`      | String | `ACTIVE` or `DISABLED`                                                                    |
| `createdAt`   | String | ISO 8601                                                                                  |
| `updatedAt`   | String | ISO 8601                                                                                  |
| `ttl`         | Number | Unix epoch — GDPR Article 5 retention enforcement (auto-deleted by DynamoDB when expired) |

> **Why `ROOT_ADMIN` as a role value instead of a separate `isRootAdmin` flag:** A single `role` field is cleaner — one field, one source of truth. No need to check two fields. Easier to read: `if role == "ROOT_ADMIN"` instead of `if role == "ADMIN" and isRootAdmin == True`.

**GSI:** `email-index` on `email` — enables direct lookup by email without scanning the whole table.
**TTL:** Enable DynamoDB TTL on `ttl` attribute. DynamoDB automatically deletes items when their TTL timestamp passes.

---

## REST API Endpoints

All endpoints require a valid JWT. Role enforcement applied per endpoint.

| Method   | Path                      | Role                                      | Description                              |
| -------- | ------------------------- | ----------------------------------------- | ---------------------------------------- |
| `POST`   | `/users`                  | ROOT_ADMIN (any role), ADMIN (AGENT only) | Create user in Cognito + DynamoDB        |
| `GET`    | `/users`                  | ADMIN, ROOT_ADMIN                         | List all users                           |
| `GET`    | `/users/{userId}`         | ROOT_ADMIN (anyone), ADMIN (non-ROOT_ADMIN), AGENT (self only) | Get user profile    |
| `PUT`    | `/users/{userId}`         | ADMIN, ROOT_ADMIN                         | Update name fields only                  |
| `PUT`    | `/users/{userId}/role`    | ROOT_ADMIN only                           | Promote/demote role                      |
| `PUT`    | `/users/{userId}/disable` | ADMIN, ROOT_ADMIN                         | Disable in Cognito + set status=DISABLED |
| `PUT`    | `/users/{userId}/enable`  | ADMIN, ROOT_ADMIN                         | Re-enable in Cognito + set status=ACTIVE |
| `DELETE` | `/users/{userId}`         | ADMIN, ROOT_ADMIN                         | Hard delete (GDPR Art. 17)               |

**Root admin protection (enforced after JWT check):**

- `ROOT_ADMIN` account cannot be disabled, deleted, or demoted by anyone including other admins
- Only `ROOT_ADMIN` can call `POST /users` with role=ADMIN/ROOT_ADMIN or `PUT /{userId}/role`
- ADMIN cannot view ROOT_ADMIN profile via `GET /users/{userId}`

**KIV — to confirm with team:**

- Can ADMIN view their own profile via `GET /users/{userId}`? Current implementation: yes (ADMIN is only blocked from viewing ROOT_ADMIN). Confirm intended behaviour.

**Error responses:**

| Condition               | HTTP status               |
| ----------------------- | ------------------------- |
| Missing or invalid JWT  | 401 Unauthorized          |
| Valid token, wrong role | 403 Forbidden             |
| User not found          | 404 Not Found             |
| Validation failure      | 422 Unprocessable Entity  |
| Internal error          | 500 Internal Server Error |

---

## Cognito Operations

**How this works:** Cognito is an AWS managed service — AWS has already built and hosts all the user management logic. Your Lambda does not define or implement these functions. It simply calls them via `boto3` (the AWS Python SDK), which makes HTTP requests to the Cognito API on your behalf.

Think of it like calling a third-party API: you configure the connection (User Pool ID, region, credentials), then call methods. AWS handles all the actual logic (creating users, storing passwords, managing groups, enforcing MFA).

```python
import boto3
cognito = boto3.client('cognito-idp', region_name='ap-southeast-1')

# Calling AWS's pre-built function — you did not write this
cognito.admin_create_user(
    UserPoolId='ap-southeast-1_xxxxxxx',  # your pool's ID from AWS console
    Username='john@email.com',
    TemporaryPassword='TempPass123!'
)
```

The **User Pool** is a Cognito concept — it is a directory of users for your application, like a database of identities. You create one in AWS (or via CloudFormation), get its ID, and configure your Lambda with it.

| Action         | Cognito API              | What AWS does for you                                                                                                   |
| -------------- | ------------------------ | ----------------------------------------------------------------------------------------------------------------------- |
| Create user    | `AdminCreateUser`        | Creates account, hashes password, sends welcome email with temp password                                                |
| Assign role    | `AdminAddUserToGroup`    | Adds user to a Cognito group (AGENT / ADMIN / ROOT_ADMIN). The group name appears in `cognito:groups` claim of the JWT. |
| Disable user   | `AdminDisableUser`       | Invalidates all existing sessions, blocks new logins                                                                    |
| Enable user    | `AdminEnableUser`        | Re-allows logins                                                                                                        |
| Delete user    | `AdminDeleteUser`        | Permanently removes from Cognito                                                                                        |
| Reset password | `AdminResetUserPassword` | Forces user to set a new password on next login                                                                         |

For **local dev**, `moto-server` (a Docker container) intercepts these boto3 calls and simulates Cognito in-memory. Your code doesn't change — only the endpoint URL boto3 points to changes via environment variable.

---

## Project Structure

```
user-service/
├── src/
│   ├── main.py                 # FastAPI app + all route definitions
│   ├── handler.py              # Lambda entry point — mangum wraps FastAPI ASGI app
│   ├── models/
│   │   ├── user_entity.py      # DB entity: UserRole, UserStatus, User (maps 1:1 to DynamoDB)
│   │   └── user_schemas.py     # API shapes: request bodies, UserResponse, TokenClaims
│   ├── business/
│   │   └── user_service.py     # Business logic — receives/returns model objects, enforces rules
│   ├── repository/
│   │   └── user_repo.py        # DynamoDB only — maps model objects ↔ DynamoDB items via boto3
│   ├── security/
│   │   └── jwt_validator.py    # OAuth 2.0 JWT validation via python-jose + JWKS
│   └── config.py               # Env vars (DynamoDB endpoint, Cognito JWKS URI, User Pool ID)
├── tests/
│   ├── unit/                   # pytest + moto — no Docker needed
│   └── integration/            # pytest against uvicorn + Docker stack (no SAM)
├── scripts/
│   └── seed_root_admin.py      # One-time bootstrap: writes ROOT_ADMIN to DynamoDB + Cognito
├── docker-compose.yml          # Local dev stack
├── build.sh                    # Packages Lambda ZIP for Terraform deployment
├── requirements.txt            # Prod deps only — bundled into Lambda ZIP
├── requirements-dev.txt        # Local dev deps — never deployed
└── .env.example
```

### Layer responsibilities

| Layer      | File                    | Owns                                            | Does NOT know about            |
| ---------- | ----------------------- | ----------------------------------------------- | ------------------------------ |
| Models     | `models/user_entity.py` | DB entity shape, enums                          | DynamoDB, HTTP, business rules |
|            | `models/user_schemas.py`| API request/response shapes, TokenClaims        | DynamoDB, HTTP, business rules |
| Routes     | `main.py`         | HTTP request/response, calls business layer     | DynamoDB, business rules       |
| Business   | `user_service.py` | Rules, role enforcement, root admin protection  | DynamoDB, HTTP                 |
| Repository | `user_repo.py`    | boto3 calls, DynamoDB expressions, item mapping | Business rules, HTTP           |

---

## Local Dev Setup (no real AWS needed)

**Docker-only approach** — no venv, no system Python installs. Docker is used for everything: running tests, running the app locally, and building the Lambda ZIP. This avoids macOS Python environment issues and ensures consistent behaviour across the team.

### Development order

1. **Unit tests** — run `pytest` inside the `app` container (moto intercepts boto3 in-process, no extra services needed)
2. **Integration tests** — bring up the full Docker stack, send real HTTP requests to uvicorn on port 8000

### Docker stack (`user-service/docker-compose.yml`)

| Container           | Image / Build           | Host Port | Replaces                                 |
| ------------------- | ----------------------- | --------- | ---------------------------------------- |
| `app`               | `Dockerfile.dev`        | 8000      | Your FastAPI service (uvicorn)           |
| `dynamodb-local`    | `amazon/dynamodb-local` | 8001      | AWS DynamoDB                             |
| `moto-server`       | `motoserver/moto`       | 5000      | AWS Cognito admin operations             |
| `cognito-simulator` | `../cognito-simulator`  | 9999      | JWT issuance + JWKS for token validation |

> **Why two Cognito containers:**
>
> - `cognito-simulator` → issues JWTs for testing + serves JWKS so the app can validate tokens. Stateless, unchanged.
> - `moto-server` → receives boto3 `AdminCreateUser` / `AdminDisableUser` etc. calls. Stores users in-memory.
>
> App JWT validation: `app → JWKS fetch → cognito-simulator:9999`
> App admin operations: `app → boto3 → moto-server:5000`

### Lambda ZIP packaging (for Terraform)

`build.sh` uses the Lambda Python 3.12 base image to produce a Linux-compatible ZIP:
```bash
./build.sh   # outputs user-service.zip
```
Terraform's `aws_lambda_function` references this ZIP. The Lambda handler is `src.handler.handler`.

---

## Implementation Steps

Each step has a brief explanation of what it does and a verification check. Complete and verify each step before moving to the next.

**Typing convention (applies to every step):** Python is dynamically typed but all code in this service must use explicit type annotations (PEP 484). Every function must declare parameter types and return type. Use `Optional[X]` for nullable values. Use types from `models/user.py` as the shared contract between layers. Run `mypy src/` to catch type errors statically. Pydantic handles runtime validation; mypy handles static analysis.

**Phase 1 — Logic (Docker only)**

> In this phase you run `pytest` inside Docker. No real AWS services needed — moto intercepts all boto3 calls in-process inside the container. No venv, no system Python installs.

---

**Step 1: Project skeleton**

> _What this does:_ Creates the folder structure and installs all dependencies. `config.py` reads environment variables so the code knows where DynamoDB and Cognito are — values differ between local dev and production without changing any code.

- Create `user-service/` with `src/`, `src/models/`, `src/business/`, `src/repository/`, `src/security/`, `tests/unit/`, `tests/integration/`, `scripts/`
- Create `requirements.txt` (prod, bundled into Lambda ZIP) with: `fastapi`, `mangum`, `python-jose[cryptography]`, `pydantic`, `python-dotenv` — **boto3 excluded** (pre-installed in Lambda runtime)
- Create `requirements-dev.txt` (local only, never deployed) with: `-r requirements.txt`, `boto3`, `boto3-stubs`, `uvicorn`, `pytest`, `pytest-asyncio`, `moto[all]`, `httpx`, `mypy`, `requests`
- Create `config.py` reading env vars: `DYNAMODB_ENDPOINT`, `COGNITO_ENDPOINT`, `COGNITO_JWKS_URI`, `COGNITO_USER_POOL_ID`, `COGNITO_AUDIENCE`
- Create `Dockerfile.dev` based on `python:3.12-slim` — installs `requirements-dev.txt`, runs uvicorn
- ✅ **Verify:** `docker build -f Dockerfile.dev -t user-service-dev .` completes without errors

---

**Step 2: Pydantic models**

> _What this does:_ Defines the shape of all data in the service. Every other layer imports and uses these models — routes use them to validate incoming request JSON, business logic passes them between functions, the repository maps them to/from DynamoDB format. Defining them first means every subsequent step has a shared, consistent data contract to work with.
>
> _What Pydantic is:_ A Python library for data validation. You declare fields and types; Pydantic automatically validates incoming data and raises errors if anything is wrong (e.g. missing required field, wrong type). FastAPI is built on Pydantic — it uses these models to auto-validate request bodies and generate the OpenAPI docs.

- Implement `models/user_entity.py` with:
  - `UserRole` enum: `ROOT_ADMIN`, `ADMIN`, `AGENT`
  - `UserStatus` enum: `ACTIVE`, `DISABLED`
  - `User` model: all DynamoDB fields (`userId`, `email`, `firstName`, `lastName`, `role`, `status`, `createdAt`, `updatedAt`, `ttl`) — maps 1:1 to DynamoDB, never exposed directly to the API
- Implement `models/user_schemas.py` with:
  - `CreateUserRequest`: fields needed to create a user (`email`, `firstName`, `lastName`, `role`)
  - `UpdateUserRequest`: fields that can be updated (`firstName`, `lastName`)
  - `ChangeRoleRequest`: body for `PUT /users/{userId}/role` — just `role: UserRole`
  - `UserResponse`: what the API returns (excludes internal fields like `ttl`). Has `from_user(user)` classmethod to convert from `User` entity.
  - `TokenClaims`: what `jwt_validator.py` returns after validating a token — `userId: str`, `role: UserRole`. Passed as the `caller` argument in every business layer function so routes never pass raw dicts around.
- ✅ **Verify:** `docker-compose run --rm app python -c "from src.models.user_entity import User; from src.models.user_schemas import CreateUserRequest, TokenClaims; print('OK')"` prints OK without errors.

---

**Step 3: JWT validator**

> _What this does:_ Builds the security gate that runs on every request. Reads the token from the `Authorization` header, fetches Cognito's public key, and validates the token is genuine, not expired, and from the right source. Returns the userId and role if valid, raises 401 if anything fails.

- Implement `security/jwt_validator.py` — all 8 validation steps from the Security Requirements section
- ✅ **Verify:** `docker-compose run --rm app pytest tests/unit/test_jwt_validator.py -v` — valid token passes, expired token returns 401, wrong audience returns 401, tampered token returns 401

---

**Step 4: DynamoDB repository**

> _What this does:_ Builds the data access layer — the only part of the code that talks directly to DynamoDB. All other code calls these functions instead of touching DynamoDB directly. This keeps database logic in one place.

- Implement `repository/user_repo.py` — functions: `create`, `get_by_id`, `get_by_email`, `get_all`, `update`, `delete`
- ✅ **Verify:** `docker-compose run --rm app pytest tests/unit/test_user_repo.py -v` — write a user, read it back, update it, delete it (moto intercepts boto3 calls in-process)

---

**Step 5: FastAPI routes (stubs)**

> _What stubs mean:_ A stub is a placeholder — the route exists and can be called, but returns a dummy `{"status": "not implemented"}` response with HTTP 501. The purpose is to verify that FastAPI starts correctly, all 8 routes are registered, and the URL structure is correct — before writing any real logic.
>
> _What `uvicorn` is:_ A lightweight web server that runs your FastAPI app directly on your machine. Used in both Phase 1 (directly on host) and Phase 2 (inside Docker). Terraform handles actual deployment to Lambda — uvicorn is for local development and testing only.
>
> _What `mangum` does:_ FastAPI is a web framework that expects to receive HTTP requests in a standard web format. Lambda receives events in a different format (JSON from API Gateway). `mangum` sits between them — it translates the Lambda event format into the HTTP format FastAPI understands. You write FastAPI code as normal; mangum handles the translation invisibly.

- Implement `main.py` — all 8 routes defined, each returning `{"status": "not implemented"}` with 501
- Implement `handler.py` — mangum wrapping the FastAPI app (this is what Lambda will call)
- ✅ **Verify:** `docker-compose up app` then open `http://localhost:8000/docs` — all 8 endpoints appear in the OpenAPI UI. This confirms FastAPI is wired correctly inside Docker.

---

**Step 6: Business logic layer**

> _What this does:_ Builds the rules layer that sits between the routes and the repository. Routes receive HTTP requests and call business logic. Business logic enforces rules (who can do what, root admin protection) and then calls the repository to read/write data. Keeping this separate means the rules are testable without needing HTTP or a database.

- Implement `business/user_service.py` — one function per operation: create, get, list, update, change role, disable, enable, delete
- Enforce root admin protection: check `role == ROOT_ADMIN` before allowing disable/delete/demote on that account
- ✅ **Verify:** `docker-compose run --rm app pytest tests/unit/test_user_service.py -v` — each operation works correctly, root admin cannot be disabled/deleted/demoted

---

**Step 7: POST /users — Create user**

> _What this does:_ Wires the first real endpoint end-to-end. When called, it: validates the JWT, checks the caller is ROOT_ADMIN, calls Cognito `AdminCreateUser` to create the identity, calls Cognito `AdminAddUserToGroup` to assign the role group, then writes the profile to DynamoDB.

- Wire: route → jwt_validator → business logic → Cognito `AdminCreateUser` + `AdminAddUserToGroup` → DynamoDB write
- ✅ **Verify:** `docker-compose run --rm app pytest tests/unit/ -v` — create a new AGENT, DynamoDB record exists with correct role and status=ACTIVE

---

**Step 8: GET /users and GET /users/{userId}**

> _What this does:_ Read-only endpoints. `GET /users` lists all users (ADMIN/ROOT_ADMIN only). `GET /users/{userId}` fetches one user — allowed for admins and for the user themselves (self-lookup).

- Wire routes → jwt_validator → business logic → DynamoDB read
- ✅ **Verify:** `docker-compose run --rm app pytest tests/unit/ -v` — existing user returns 200, non-existent user returns 404, AGENT calling `GET /users` gets 403

---

**Step 9: PUT /users/{userId} — Update name**

> _What this does:_ Allows admins to update a user's first and last name only. Role and status changes are handled by dedicated endpoints — this endpoint deliberately ignores those fields even if they are sent in the request body.

- Wire route → jwt_validator → business logic → DynamoDB update (firstName, lastName only, ignore everything else)
- ✅ **Verify:** `docker-compose run --rm app pytest tests/unit/ -v` — name update succeeds, sending a role field in the body has no effect on the stored role

---

**Step 10: PUT /users/{userId}/role — Change role**

> _What this does:_ Promotes or demotes a user's role (e.g. AGENT → ADMIN). Updates the Cognito group (which changes what is in future JWTs) and updates the DynamoDB role field. Restricted to ROOT_ADMIN only. Cannot demote ROOT_ADMIN.

- Wire route → jwt_validator (check ROOT_ADMIN) → Cognito `AdminRemoveUserFromGroup` (old group) + `AdminAddUserToGroup` (new group) → DynamoDB role update
- ✅ **Verify:** `docker-compose run --rm app pytest tests/unit/ -v` — ADMIN calling this gets 403, ROOT_ADMIN can promote AGENT to ADMIN, attempt to change ROOT_ADMIN's role returns 403

---

**Step 11: PUT /users/{userId}/disable and /enable**

> _What this does:_ Disable blocks a user from logging in (Cognito invalidates their sessions and blocks new ones) and marks them DISABLED in DynamoDB. Enable reverses this. Cannot be used on ROOT_ADMIN.

- Wire routes → jwt_validator → Cognito `AdminDisableUser` / `AdminEnableUser` → DynamoDB status update
- ✅ **Verify:** `docker-compose run --rm app pytest tests/unit/ -v` — disable sets status=DISABLED, enable sets status=ACTIVE, disabling ROOT_ADMIN returns 403

---

**Step 12: DELETE /users/{userId}**

> _What this does:_ Permanently removes the user from both Cognito (identity deleted, cannot log in ever again) and DynamoDB (profile deleted). This is the GDPR Article 17 hard delete. Cannot be used on ROOT_ADMIN.

- Wire route → jwt_validator → Cognito `AdminDeleteUser` → DynamoDB delete
- ✅ **Verify:** `docker-compose run --rm app pytest tests/unit/ -v` — user is removed from both stores, fetching the deleted user returns 404, deleting ROOT_ADMIN returns 403

---

**Step 13: Full unit test pass**

> _What this does:_ Runs all unit tests together to confirm nothing broken across steps.

- ✅ **Verify:** `docker-compose run --rm app pytest tests/unit/ -v` — all tests pass with 0 failures

---

**Phase 2 — Infrastructure (Docker)**

> In this phase you wrap the working logic in the Lambda + API Gateway layer and run everything in Docker. The code does not change — only the runtime environment changes.

---

**Step 14: Docker stack**

> _What this does:_ Sets up the three local containers that replace AWS services. `dynamodb-local` replaces AWS DynamoDB. `moto-server` replaces AWS Cognito for admin operations. `cognito-simulator` replaces AWS Cognito for JWT issuance and validation.

- Write `docker-compose.yml` with dynamodb-local, moto-server, cognito-simulator
- ✅ **Verify:** `docker-compose up` — all 3 containers show healthy status

---

**Step 15: Table creation + seed script**

> _What this does:_ Creates the `users` DynamoDB table in the local container with the correct schema, GSI, and TTL config. The seed script writes the ROOT_ADMIN record directly to DynamoDB (bypassing the API) so you have an admin account to test with.

- Write table creation + TTL enable script
- Write `scripts/seed_root_admin.py` — writes ROOT_ADMIN record to DynamoDB local + creates matching user in moto-server Cognito
- ✅ **Verify:** run the seed script, then scan the table: `aws dynamodb scan --table-name users --endpoint-url http://localhost:8000` — ROOT_ADMIN record appears

---

**Step 17: Uvicorn in Docker + build script**

> _What this does:_ Runs the FastAPI app inside a Docker container (alongside the existing stack) using uvicorn — no SAM needed. Deployment is handled by Terraform, not SAM. A `build.sh` script packages the Lambda ZIP that Terraform's `aws_lambda_function` resource references.
>
> _Why no SAM:_ The team uses Terraform for all infrastructure. SAM is not used for deployment. Uvicorn provides sufficient local testing of the application logic; Lambda-specific runtime behaviour is validated on real AWS via Terraform deploys.

- Add a `user-service` container to `docker-compose.yml` running `uvicorn src.main:app --host 0.0.0.0 --port 8000 --reload`
- Write `build.sh` — installs prod deps into `./package/`, copies `src/` in, zips to `user-service.zip`
- Write `.env` (from `.env.example`) pointing at Docker container hostnames
- ✅ **Verify:** `docker-compose up` starts all containers; `GET http://localhost:8000/docs` shows the OpenAPI UI

---

**Step 18: Integration tests**

> _What this does:_ Tests the full end-to-end flow — real HTTP requests → uvicorn (port 8000) → moto-server (Cognito) + DynamoDB local. This confirms all layers work together against real HTTP, not just individual units.

- Write integration tests sending real HTTP requests to `http://localhost:8000`
- ✅ **Verify:** `docker-compose run --rm app pytest tests/integration/ -v` — all pass with the full Docker stack running

---

**Step 19: Production Cognito config**

> _What this does:_ Configures the real AWS Cognito User Pool with MFA required. This cannot be tested locally — moto and the cognito-simulator do not enforce MFA. Must be done on real AWS.

- Configure real Cognito User Pool: `MFAConfiguration: ON`, `SoftwareTokenMfaConfiguration: Enabled`
- ✅ **Verify:** create a test user in real Cognito, log in, confirm TOTP setup is forced on first login before any token is issued

---

**Step 20: Frontend wiring**

> _What this does:_ Connects the `frontend/src/features/users` UI to the deployed user-service REST endpoints so admins can manage users through the browser.

- Wire `frontend/src/features/users` to the user-service endpoints
- ✅ **Verify:** create a user via the frontend UI, the user appears in the user list

---

## GDPR Compliance Checklist

See @gdpr_requirements.md for full details.

| Requirement            | Article | Implementation                                           |
| ---------------------- | ------- | -------------------------------------------------------- |
| Hard delete on request | Art. 17 | `DELETE /users/{userId}` removes from Cognito + DynamoDB |
| Data retention         | Art. 5  | TTL on DynamoDB; set on create                           |
| No raw PII in logs     | Art. 5  | Hash field values before any log write                   |
| Data minimization      | Art. 5  | Only fields in table design above                        |

---

## Current Status (as of 2026-03-13)

**Phase 1 complete + Phase 2 local integration complete.**

Completed:
- All source files written and reviewed
- Models split into `user_entity.py` (DB entity) and `user_schemas.py` (API shapes)
- Business logic updated: ADMIN can create AGENTs only, ROOT_ADMIN can create anyone
- `get_user` updated: ADMIN blocked from viewing ROOT_ADMIN profile
- Unit tests passing (41/41)
- Integration tests passing against Docker stack (`docker-compose run --rm app pytest tests/integration/ -v -s`)
- Frontend Step 20 wiring updated in API mode for user-service endpoints:
        - user payload mapping (`userId/status/role`) to frontend shape
        - corrected endpoint methods (`PUT /users/{id}/disable`, `PUT /users/{id}/enable`)
        - role updates via `PUT /users/{id}/role`
        - create/edit modals aligned to backend contract (no manual user ID, update name + role)

**Remaining production step:**

1. **Step 19** — configure real AWS Cognito MFA (`MFAConfiguration=ON`, `SoftwareTokenMfaConfiguration=Enabled`) and validate first-login TOTP flow in AWS.

---

## Open Questions

- **Root admin production bootstrap:** Manually create in AWS Cognito console + run `seed_root_admin.py` pointing at production DynamoDB once on first deploy.
- **MFA method:** TOTP confirmed. SMS MFA not used — has SIM-swap risks and per-message costs.
