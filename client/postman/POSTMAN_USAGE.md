# Postman Collections and Environments Guide

This guide explains how to use the Postman files in `client/postman` for local and production testing.

## Files

- `client-service.postman_collection.json`
- `client-service.local.postman_environment.json`
- `client-service.prod.postman_collection.json`
- `client-service.prod.postman_environment.json`
- `client-service.monitoring.postman_collection.json` (optional monitoring flow)

## 1. Import into Postman

1. Open Postman.
2. Click `Import`.
3. Import both:
- the collection JSON
- the matching environment JSON
4. Select the imported environment from the environment dropdown.

## 2. Local Flow

Use:

- Collection: `client service`
- Environment: `client service local`

Typical local run:

1. Run token request first.
2. Run the remaining requests (or folder/entire collection).

## 3. Prod Flow (Recommended Order)

Use:

- Collection: `client service Prod`
- Environment: `client service prod`

Top-level bootstrap requests (interactive PKCE):

1. `bootstrap refresh token (agent 1, interactive PKCE)`
2. `bootstrap refresh token (agent 2, interactive PKCE)`
3. `bootstrap refresh token (admin, interactive PKCE)`

Run each bootstrap once to seed refresh tokens for each identity.

Then run:

- Folder: `Client API requests (run in 1 shot)`

The folder starts with token refresh requests and then runs API calls.

## 4. Interactive PKCE Bootstrap (Per Identity)

For each bootstrap request:

1. Click `Send` once.
2. Copy the generated `authUrl...` environment variable.
3. Open URL in browser and sign in.
4. Copy `code` parameter from the resultant URL.
5. Paste into matching env var:
- `authCodeAgent1` / `authCodeAgent2` / `authCodeAdmin`
6. Click `Send` again.

Expected result:

- `refreshToken` or `refreshTokenAgent2` or `refreshTokenAdmin` gets saved.

Note:

- `prompt=login` and `max_age=0` are included to force re-authentication.
- Browser session behavior can still vary; use incognito if needed.

## 5. Token/Variable Overview (Prod)

Core variables:

- `baseUrl`
- `cognitoUrl`
- `cognitoClientId`
- `redirectUri`

Agent/admin refresh tokens:

- `refreshToken`
- `refreshTokenAgent2`
- `refreshTokenAdmin`

Access tokens:

- `token` (agent bearer token for most requests)
- `adminToken` (for admin-specific check request)

## 6. Refresh Token Behavior

- Refresh token grant does not require username/password.
- It requires:
- `grant_type=refresh_token`
- `client_id`
- `refresh_token`
- Refresh token TTL for this app client is expected to be around 30 days (subject to Cognito config).
- Using a refresh token does not automatically reset expiry unless Cognito rotates and returns a new refresh token.

## 7. Viewing Console Logs in Postman

Open Postman Console:

- Windows/Linux: `Ctrl + Alt + C`
- macOS: `Cmd + Option + C`

Useful logs include:

- generated auth URLs
- token refresh diagnostics

## 8. Common Issues

### `Missing refreshToken...`

Cause:

- Bootstrap for that identity was not completed.

Fix:

1. Run the matching bootstrap request.
2. Complete login/code exchange.

### Verify endpoint returns placeholder message

Cause:

- `/api/v1/clients/*/verify` is routed by ALB to a verification Lambda in deployed infra, not necessarily to client-service controller.

### Delete request fails with `/api/v1/clients/` (missing ID)

Cause:

- `clientId1` or `clientId2` variable is empty at runtime.

Fix:

1. Ensure create-client requests ran successfully first.
2. Confirm active environment and variable scope.

## 9. Important Final Note: Simpler Alternative Login Flow

If you do not want to go through PKCE bootstrap + refresh-token setup for each identity, you can use a simpler non-interactive token flow (for example `USER_PASSWORD_AUTH`) so Postman can fetch access tokens directly from username/password.

This only works if Cognito app client configuration allows it.

Required Cognito change:

1. In Cognito User Pool -> App clients -> your app client
2. Enable the app client auth flow `ALLOW_USER_PASSWORD_AUTH`
3. Save and redeploy config if needed

Important cons/tradeoffs:

1. Higher credential exposure risk
- Username/password are sent directly by scripts/tools (Postman, CI, logs if mishandled).

2. Weaker security posture for public-client patterns
- PKCE is generally the safer default for browser/mobile-style authentication.

3. Easier misuse in automation
- Non-interactive password flow can be abused if rate limits, MFA, monitoring, and alerting are weak.

4. Environment drift risk
- Teams may accidentally use dev-style direct-password flow in places where interactive PKCE was intended.

Recommendation:

- Keep PKCE + refresh-token flow for production-like usage.
- Use direct password flow only in controlled dev/test contexts where the security tradeoff is accepted.

