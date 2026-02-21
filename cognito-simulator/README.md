# Cognito Simulator

A shared, lightweight local mock of AWS Cognito for development. It issues JWT tokens and serves a JWKS endpoint so services (e.g. client-service, or any other Cognito-validating app) can validate authentication without connecting to real Cognito. Tokens include `sub`, `aud`, and `cognito:groups` in the same format Cognito uses, so you can develop and test RBAC locally across multiple services.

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
curl "http://localhost:9999/token?sub=agent-1&groups=AGENT"

# ADMIN role
curl "http://localhost:9999/token?sub=admin&groups=ADMIN"

# Both roles
curl "http://localhost:9999/token?sub=super&groups=ADMIN,AGENT"

# Custom audience (for services that use a different client id)
curl "http://localhost:9999/token?sub=user&groups=AGENT&aud=my-service"

# Override issuer when client sees cognito differently (e.g. client local: &issuer=http://localhost:9999)
curl "http://localhost:9999/token?sub=agent-1&groups=AGENT&issuer=http://localhost:9999"
```

Response:

```json
{
  "access_token": "eyJ...",
  "token_type": "Bearer",
  "expires_in": 3600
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
