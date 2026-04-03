## audit-query-lambda (local dev)

This folder contains the audit-log read API used by the frontend dashboards:

- `GET /api/v1/logs/recent?limit=20`
- `GET /api/v1/clients/{clientId}/activity?limit=50`
- `DELETE /api/v1/logs/client/{clientId}` (GDPR audit-log erasure)

For local development we run the Lambda handler via a tiny HTTP wrapper (`local_server.py`) on `http://localhost:9000`.

### Local run order (PowerShell)

#### 1) Start local client-service (Docker)

```powershell
cd "client"
docker compose up --build
```

Client service is exposed at `http://localhost:8082`.

#### 2) Start audit-query locally (reads AWS DynamoDB, calls local client-service)

```powershell
cd "audit-query-lambda"
python -m pip install -r requirements.txt
python local_server.py
```

Audit-query local server listens on `http://localhost:9000`.

#### 3) Start frontend

```powershell
cd "frontend"
npm install
npm run dev
```

### Run tests (PowerShell)

```powershell
cd "audit-query-lambda"
python -m venv .venv
.\.venv\Scripts\Activate.ps1
python -m pip install --upgrade pip
python -m pip install -r requirements-dev.txt
python -m pytest -q
deactivate
```

### Critical prerequisite (AGENT flow)

For the Agent dashboard, audit-query must call `GET /api/v1/clients` on the client-service to scope which clients an agent can see. It forwards the same `Authorization: Bearer <token>` header it received.

That means your local `client-service` must be configured to validate the same tokens that audit-query/your frontend are using (e.g., AWS Cognito vs cognito-simulator). If client-service is still pointed at the local cognito-simulator JWKS/issuer but the frontend is using AWS Cognito tokens, the client lookup will fail and the dashboard can 500.

