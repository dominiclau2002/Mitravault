# User Service

REST API for CRM user management (agents and admins). Built with Python 3.12, FastAPI, and AWS Lambda (via Mangum). Runs locally using Docker — no real AWS account needed.

---

## What this service does

- Create, read, update, disable, enable, and delete CRM staff accounts (agents/admins)
- Validates JWT tokens on every request (OAuth 2.0 / Zero Trust)
- Stores user profiles in DynamoDB; identity (auth, passwords, roles) in Cognito

---

## Dependencies — other services required

This service does not run in isolation. It depends on three other services:

| Service | What it replaces locally | Default port |
|---|---|---|
| `dynamodb-local` | AWS DynamoDB — stores user profiles | 8001 (host) |
| `moto-server` | AWS Cognito — handles admin operations (create/disable/delete users) | 5001 (host) |
| `cognito-simulator` | AWS Cognito — issues JWTs for testing + serves JWKS so the app can validate tokens | 9999 (host) |

All three are defined in `docker-compose.yml` and start automatically when you bring up the stack.

---

## Running the service locally

### Prerequisites

- Docker Desktop installed and running
- From the `user-service/` directory for all commands below

### 1. Start the full stack

```bash
cd user-service
docker-compose up --build
```

This starts all four containers:
- `dynamodb-local` — local DynamoDB
- `moto-server` — local Cognito (for admin ops)
- `cognito-simulator` — local JWT issuer + JWKS endpoint
- `app` — the FastAPI service on port 8000

The `app` container runs `start.sh` on startup which:
1. Waits for `dynamodb-local` and `moto-server` to be ready
2. Creates the `users` DynamoDB table
3. Creates the Cognito user pool and groups in moto-server
4. Seeds the ROOT_ADMIN account
5. Starts uvicorn (the web server)

### 2. Verify it's running

```bash
curl http://localhost:8000/docs
```

Opens the auto-generated OpenAPI UI listing all endpoints. Or check health:

```bash
curl http://localhost:8000/health
```

### 3. Get a token for manual testing

```bash
# Get a ROOT_ADMIN token (use the seeded ROOT_ADMIN user ID)
curl "http://localhost:9999/token?user=00000000-0000-0000-0000-000000000001&groups=ROOT_ADMIN&aud=user-service&issuer=http://cognito-simulator:9999"
```

Use the returned `access_token` as a Bearer token in requests:

```bash
curl http://localhost:8000/users \
  -H "Authorization: Bearer <access_token>"
```

### 4. Stop the stack

```bash
docker-compose down
```

---

## Running the tests

### Unit tests (no Docker stack needed — uses moto in-process)

```bash
docker-compose run --rm app pytest tests/unit/ -v
```

### Integration tests (requires the full stack to be running first)

```bash
# Start the stack if not already running
docker-compose up -d --build

# Run integration tests
docker-compose run --rm app pytest tests/integration/ -v
```

### Run all tests

```bash
docker-compose run --rm app pytest tests/ -v
```

**What the test command means:**

| Part | Meaning |
|---|---|
| `docker-compose run` | Start a one-off container using a service definition |
| `--rm` | Delete the container after it exits |
| `app` | Use the `app` service (Python container with all dependencies) |
| `pytest tests/integration/ -v` | Run pytest verbosely on the given folder |

Tests run inside Docker so they can reach other containers by hostname (`cognito-simulator`, `dynamodb-local`, `moto-server`). These hostnames only resolve inside the Docker network — running pytest directly on your host machine will fail.

---

## Project structure

```
user-service/
├── src/
│   ├── main.py              # FastAPI app + all route definitions + CORS + /api/auth
│   ├── handler.py           # Lambda entry point (Mangum wraps FastAPI for Lambda)
│   ├── config.py            # Env var config (DynamoDB, Cognito endpoints, etc.)
│   ├── models/
│   │   ├── user_entity.py   # DynamoDB entity: UserRole, UserStatus, User
│   │   └── user_schemas.py  # API shapes: request/response models, TokenClaims
│   ├── business/
│   │   └── user_service.py  # Business logic + role enforcement + root admin protection
│   ├── repository/
│   │   └── user_repo.py     # DynamoDB read/write via boto3
│   └── security/
│       └── jwt_validator.py # JWT validation (signature, issuer, audience, expiry, claims)
├── tests/
│   ├── unit/                # pytest + moto (no Docker needed)
│   └── integration/         # pytest against live Docker stack
├── scripts/
│   ├── create_table.py      # Creates the DynamoDB users table
│   ├── init_cognito.py      # Creates Cognito user pool + groups in moto-server
│   └── seed_root_admin.py   # Seeds the ROOT_ADMIN account on first startup
├── start.sh                 # Container startup script (waits → init → seed → uvicorn)
├── docker-compose.yml       # Local dev stack (app + dynamodb-local + moto-server + cognito-simulator)
├── Dockerfile.dev           # Docker image for local dev
├── build.sh                 # Packages Lambda ZIP for Terraform deployment
├── requirements.txt         # Production dependencies (bundled into Lambda ZIP)
├── requirements-dev.txt     # Dev/test dependencies (never deployed)
└── .env.example             # Template for local env vars
```

---

## API endpoints

All endpoints require a valid JWT in the `Authorization: Bearer <token>` header.

| Method | Path | Role required | Description |
|---|---|---|---|
| `POST` | `/api/auth` | None | Local dev login — returns a JWT (not used in production) |
| `POST` | `/users` | ROOT_ADMIN or ADMIN (AGENT only) | Create a new user |
| `GET` | `/users` | ADMIN, ROOT_ADMIN | List all users |
| `GET` | `/users/{userId}` | ROOT_ADMIN (anyone), ADMIN (non-ROOT_ADMIN), AGENT (self only) | Get user profile |
| `PUT` | `/users/{userId}` | ADMIN, ROOT_ADMIN | Update first/last name |
| `PUT` | `/users/{userId}/role` | ROOT_ADMIN only | Promote or demote role |
| `PUT` | `/users/{userId}/disable` | ADMIN, ROOT_ADMIN | Disable account |
| `PUT` | `/users/{userId}/enable` | ADMIN, ROOT_ADMIN | Re-enable account |
| `DELETE` | `/users/{userId}` | ADMIN, ROOT_ADMIN | Hard delete (GDPR Art. 17) |

ROOT_ADMIN account cannot be disabled, deleted, or demoted by anyone.
