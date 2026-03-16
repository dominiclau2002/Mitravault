# CRM Frontend (React + Tailwind)

CRM web app built with Vite + React (JavaScript) and Tailwind CSS.

## Tech Stack

- React (JavaScript, `.jsx`)
- React Router
- Tailwind CSS
- Vite
- ESLint + Prettier

## Run Locally

1. Install dependencies:

```bash
npm install
```

2. Start development server:

```bash
npm run dev
```

3. Build for production:

```bash
npm run build
```

4. Lint code:

```bash
npm run lint
```

## Runtime Modes

Runtime config lives in [`src/config/env.js`](./src/config/env.js).

- `VITE_USE_MOCK=true` (default): all services use in-memory mock adapters.
- `VITE_USE_CLIENT_API=true`: client-domain service (`clientService`) calls backend `Client Service` APIs while non-client domains stay mock-backed.
- `VITE_USE_MOCK=false`: all services call API endpoints through `apiClient`.

Optional `.env` example:

```bash
VITE_USE_MOCK=true
VITE_USE_CLIENT_API=true
VITE_API_BASE_URL=
VITE_REQUEST_TIMEOUT_MS=10000
VITE_CLIENT_API_BASE_PATH=/api/v1/clients
VITE_DEV_TOKEN_ENDPOINT=/dev-cognito/token
VITE_COGNITO_ISSUER=http://localhost:9999
VITE_COGNITO_AUDIENCE=client-service
```

## Client-Service Hybrid Integration (Local Dev)

This repo supports a hybrid mode where frontend client CRUD/verify is linked to `client-service` while auth/users/accounts/transactions remain mock.

### 1) Start backend stack

Follow the backend docs in `client/docs`:

```bash
cd client
cp .env.example .env
docker compose --profile app up --build
```

Verify backend health:

```bash
curl http://localhost:8080/actuator/health
```

### 2) Start frontend in hybrid mode

Create/update `frontend/.env`:

```bash
VITE_USE_MOCK=true
VITE_USE_CLIENT_API=true
VITE_API_BASE_URL=
VITE_CLIENT_API_BASE_PATH=/api/v1/clients
VITE_DEV_TOKEN_ENDPOINT=/dev-cognito/token
VITE_COGNITO_ISSUER=http://localhost:9999
VITE_COGNITO_AUDIENCE=client-service
```

Start frontend:

```bash
cd frontend
npm install
npm run dev
```

In this mode Vite proxies:
- `/api` -> `http://localhost:8080`
- `/dev-cognito/token` -> `http://localhost:9999/token`

Login still uses mock users, but token storage is replaced with a real JWT from the cognito simulator when `VITE_USE_CLIENT_API=true`.

### 3) Known limitations in hybrid mode

- Backend currently exposes only single-client CRUD/verify endpoints; no list/summary/log endpoints.
- Frontend uses a local known-client-id registry to populate the client list.
- Use `Open by Client ID` in Manage Clients to load existing backend clients not yet in local registry.
- Client profile hides Accounts and Activity Logs tabs when `VITE_USE_CLIENT_API=true`.

## Sample Login Accounts (Mock)

Credentials are defined only in [`src/services/mockStore.js`](./src/services/mockStore.js).

- `admin@crm.com` / `Admin@1234`
- `agent1@crm.com` / `Agent@1234`

If you want different passwords, update them in the `mockState.users` array inside `src/services/mockStore.js`.

## Architecture Overview

- `src/context/AuthContext.jsx`: auth state, login/logout, localStorage hydration.
- `src/routes/AppRouter.jsx`: route map, protected routes, role guards, redirects.
- `src/services/`: mock-first service layer with API-ready switch.
  - `apiClient.js`: fetch wrapper, auth header, timeout, 401 hook, normalized errors.
  - `authService.js`, `userService.js`, `clientService.js`, `accountService.js`, `transactionService.js`.
- `src/features/`: domain modules (auth/users/clients/accounts/transactions/logs).
- `src/components/`: reusable UI primitives, layout shell, feedback states.
- `src/pages/`: route-level composition for all required pages.

## Roles and Access

- `admin`:
  - user/account management
  - root admin cannot be disabled in mock mode
- `agent`:
  - manages only assigned clients
  - data-access checks are enforced in services (mock mode)

## Notes

- Client-service hybrid mode is available without changing backend APIs.
- Full cross-service backend integration (users/accounts/transactions/logs) is not yet enabled in this frontend.
