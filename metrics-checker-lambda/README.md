# Metrics Checker Lambda

Lambda function that checks monitoring endpoints using Cognito machine-to-machine authentication.

## Local run (no edits required)

```bash
cd metrics-checker-lambda
cp .env.example .env
python run_local.py
```

This `.env.example` matches `cognito-simulator/.env.example` defaults.

## Environment variables

- `COGNITO_TOKEN_URL` (required): Cognito `/oauth2/token` URL.
- `COGNITO_CLIENT_ID` (required): app client id for `client_credentials`.
- `COGNITO_CLIENT_SECRET` (required): app client secret.
- `COGNITO_SCOPE` (optional): space-delimited scopes to request.
- `METRICS_ENDPOINTS` (required): comma-separated metrics URLs to check.
- `HTTP_TIMEOUT_SECONDS` (optional, default `6`): timeout for token and endpoint requests.

## Handler

- `handler.lambda_handler`

## Event override

You can override endpoints per invocation:

```json
{
  "endpoints": "https://client.example.com/api/v1/monitoring/inbox,https://account.example.com/api/v1/monitoring/inbox"
}
```

If `endpoints` is omitted, `METRICS_ENDPOINTS` is used.

## Behavior

- Requests Cognito token with `grant_type=client_credentials`.
- Calls each metrics endpoint with `Authorization: Bearer <token>`.
- Returns check summary.
- Raises an error if any endpoint fails (non-2xx or network error), so CloudWatch alarms can trigger.
