# Cognito Simulator

A lightweight local mock of AWS Cognito for development. It issues JWT tokens and serves a JWKS endpoint so services can validate tokens without calling real Cognito.

It supports:
- user-style tokens via `GET /token`
- machine-to-machine tokens via `POST /oauth2/token` with `grant_type=client_credentials`

## API endpoints

| Method | Endpoint | Purpose |
|---|---|---|
| `GET` | `/.well-known/openid-configuration` | OpenID discovery metadata |
| `GET` | `/.well-known/jwks.json` | Public signing keys for JWT verification |
| `GET` | `/token` | Generate a signed user-style JWT for testing |
| `POST` | `/oauth2/token` | OAuth2 client_credentials token endpoint |
| `GET` | `/verify` | Verify JWT via query param (`?token=...`) |
| `POST` | `/verify` | Verify JWT via JSON body (`access_token` or `token`) |
| `GET` | `/health` | Health check |

## Run locally

```bash
cd cognito-simulator
cp .env.example .env
npm install
npm start
```

Simulator runs at `http://localhost:9999`.

On first startup, the simulator generates `private.pem` and `public.pem` locally if missing.
These files are gitignored and must not be committed.

## User-style token (`GET /token`)

Query params:
- `user` (preferred; aliases: `userId`, `username`, `sub`) -> JWT `sub`
- `groups` (comma-separated) -> `cognito:groups`
- `aud` or `audience` (optional)
- `issuer` (optional)

```bash
curl "http://localhost:9999/token?user=agent-1&groups=AGENT&issuer=http://localhost:9999&aud=client-service"
```

## Client-credentials token (`POST /oauth2/token`)

Supports:
- `grant_type=client_credentials`
- `client_secret_basic` auth (preferred), or `client_secret_post`

```bash
curl -X POST "http://localhost:9999/oauth2/token" \
  -u "metrics-checker-local:metrics-checker-local-secret" \
  -H "Content-Type: application/x-www-form-urlencoded" \
  -d "grant_type=client_credentials&scope=monitoring.inbox.read"
```

## Environment variables

| Variable | Default | Description |
|---|---|---|
| `PORT` | `9999` | Server port |
| `HOST` | `0.0.0.0` | Listen address |
| `ISSUER` | `http://localhost:9999` | JWT issuer claim |
| `BASE_URL` | same as `ISSUER` | Discovery/JWKS base URL |
| `AUDIENCE` | `client-service` | Default `aud` claim for issued tokens |
| `TOKEN_TTL_SEC` | `3600` | Token TTL in seconds |
| `CLIENT_CREDENTIALS_CLIENT_ID` | `metrics-checker-local` | Default OAuth client id |
| `CLIENT_CREDENTIALS_CLIENT_SECRET` | `metrics-checker-local-secret` | Default OAuth client secret |
| `CLIENT_CREDENTIALS_SECRET` | _(optional legacy alias)_ | Backward-compatible alias for `CLIENT_CREDENTIALS_CLIENT_SECRET` |
| `CLIENT_CREDENTIALS_SCOPE` | `monitoring.inbox.read` | Default scope if request omits one |
| `CLIENT_CREDENTIALS_MAP_JSON` | empty | Optional JSON map of extra clients (`{"id":"secret"}`) |
