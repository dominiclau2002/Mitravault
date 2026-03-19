# CRM Frontend (React + Tailwind)

Standalone frontend-only CRM web app built with Vite + React (JavaScript) and Tailwind CSS.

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

## Mock Mode vs API Mode

Runtime config lives in [`src/config/env.js`](./src/config/env.js).

- `VITE_USE_MOCK=true` (default): uses in-memory mock adapters in the service layer.
- `VITE_USE_MOCK=false`: service files call API endpoints through `apiClient`.

Optional `.env` example:

```bash
VITE_USE_MOCK=false
VITE_API_BASE_URL=http://localhost:8000
VITE_REQUEST_TIMEOUT_MS=10000
```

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

- Frontend only: no backend, database, or server-side logic is implemented.
- UI is designed to swap from mock adapters to Java backend APIs with minimal service-layer changes.
