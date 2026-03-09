# Cognito Simulator

A shared, lightweight local mock of AWS Cognito for development. It issues JWT tokens and serves a JWKS endpoint so services (e.g. client-service, or any other Cognito-validating app) can validate authentication without connecting to real Cognito. Tokens include `sub`, `aud`, and `cognito:groups` in the same format Cognito uses, so you can develop and test RBAC locally across multiple services.

## API endpoints

| Method | Endpoint | Purpose |
|---|---|---|
| `GET` | `/.well-known/openid-configuration` | OpenID discovery metadata |
| `GET` | `/.well-known/jwks.json` | Public signing keys for JWT verification |
| `GET` | `/token` | Generate a signed JWT for testing |
| `GET` | `/verify` | Verify JWT via query param (`?token=...`) |
| `POST` | `/verify` | Verify JWT via JSON body (`access_token` or `token`) |
| `GET` | `/health` | Health check |

This table is a summary. Endpoint details and examples are below.

### `GET /.well-known/openid-configuration`

- Returns issuer, JWKS URI, and token endpoint metadata.

<details>
  <summary>cURL example</summary>

```bash
curl "http://localhost:9999/.well-known/openid-configuration"
```

</details>

### `GET /.well-known/jwks.json`

- Returns public RSA key set used to verify simulator-issued JWTs.

<details>
  <summary>cURL example</summary>

```bash
curl "http://localhost:9999/.well-known/jwks.json"
```

</details>

### `GET /token`

- Generates a signed JWT.
- Query params:
  - `user` (preferred; aliases: `userId`, `username`, `sub`) -> JWT `sub`
  - `groups` (comma-separated) -> `cognito:groups` claim
  - `aud` or `audience` (optional) -> audience claim
  - `issuer` (optional) -> issuer claim override

<details>
  <summary>cURL example</summary>

```bash
curl "http://localhost:9999/token?user=agent-1&groups=AGENT&issuer=http://localhost:9999&aud=client-service"
```

</details>

<details>
  <summary>Example response</summary>

```json
{
  "access_token": "eyJ...",
  "token_type": "Bearer",
  "expires_in": 3600,
  "subject": "agent-1",
  "groups": ["AGENT"],
  "audience": "client-service",
  "issuer": "http://localhost:9999"
}
```

</details>

### `GET /verify`

- Verifies JWT signature and claims using simulator keys.
- Query param:
  - `token` (required)

<details>
  <summary>cURL example</summary>

```bash
curl "http://localhost:9999/verify?token=<JWT>"
```

</details>

### `POST /verify`

- Verifies JWT from JSON body.
- Request body:
  - `{ "access_token": "<JWT>" }` or `{ "token": "<JWT>" }`

<details>
  <summary>cURL example</summary>

```bash
curl -X POST "http://localhost:9999/verify" \
  -H "Content-Type: application/json" \
  -d '{"access_token":"<JWT>"}'
```

</details>

### `GET /health`

- Returns simulator health status and configured issuer.

<details>
  <summary>cURL example</summary>

```bash
curl "http://localhost:9999/health"
```

</details>

## Run locally

From project root (or `cd ../cognito-simulator` from `client/`):

```bash
cd cognito-simulator
npm install
npm start
```

Simulator runs at `http://localhost:9999`.

## Get a test token

```bash
# AGENT role
curl "http://localhost:9999/token?user=agent-1&groups=AGENT"

# ADMIN role
curl "http://localhost:9999/token?user=admin&groups=ADMIN"

# Both roles
curl "http://localhost:9999/token?user=super&groups=ADMIN,AGENT"

# Custom audience (for services that use a different client id)
curl "http://localhost:9999/token?user=user&groups=AGENT&aud=my-service"

# Override issuer when client sees cognito differently (e.g. client local: &issuer=http://localhost:9999)
curl "http://localhost:9999/token?user=agent-1&groups=AGENT&issuer=http://localhost:9999"
```

`user` is the preferred query param for the JWT subject (`sub`). Backward-compatible aliases are also supported: `userId`, `username`, and `sub`.

Response:

```json
{
  "access_token": "eyJ...",
  "token_type": "Bearer",
  "expires_in": 3600,
  "subject": "agent-1",
  "groups": ["AGENT"],
  "audience": "client-service",
  "issuer": "http://localhost:9999"
}
```

Use `access_token` as Bearer token in your requests.

## Using from a service

1. Start the simulator: `cd cognito-simulator && npm start` (or `cd ../cognito-simulator && npm start` from `client/`)
2. Configure your service to use `http://localhost:9999` as issuer and `http://localhost:9999/.well-known/jwks.json` as JWKS URI
3. Add `Authorization: Bearer <access_token>` to your client

## Docker Compose

The simulator sits alongside `client/`. From a compose file in `client/`:

```yaml
cognito-simulator:
  build: ../cognito-simulator
  # ...
```

Point your app's `COGNITO_ISSUER_URI` and `COGNITO_JWKS_URI` at the simulator service (e.g. `http://cognito-simulator:9999` when using Docker Compose networking).

## Environment variables

| Variable    | Default                    | Description                                                       |
|------------|----------------------------|-------------------------------------------------------------------|
| `PORT`     | 9999                       | Server port                                                       |
| `HOST`     | 0.0.0.0                    | Listen address                                                    |
| `ISSUER`   | http://localhost:9999      | Issuer in JWT — must match how **client-service** sees cognito. Set to `http://cognito-simulator:9999` in Docker. |
| `BASE_URL` | same as ISSUER             | Used for OpenID discovery                                         |
| `AUDIENCE` | client-service             | Default audience claim                                           |
| `TOKEN_TTL_SEC` | 3600                   | Token expiry in seconds                                          |
