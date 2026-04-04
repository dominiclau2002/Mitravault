# OWASP ZAP (Client Service, Real AWS Cognito, Docker-Only)

This guide is Docker-only end-to-end:

- app stack runs via root `docker-compose.yml`
- ZAP runs in Docker
- target URL inside Docker network is `http://client-service:8080`
- authentication uses real Cognito tokens

## 1) Configure real Cognito in `client/.env`

Set:

- `COGNITO_ISSUER_URI=https://cognito-idp.<region>.amazonaws.com/<user_pool_id>`
- `COGNITO_JWKS_URI=https://cognito-idp.<region>.amazonaws.com/<user_pool_id>/.well-known/jwks.json`
- `COGNITO_AUDIENCE=<app_client_id_expected_by_api>`

## 2) Start full stack in Docker

```powershell
docker compose up -d --build
```

Optional quick health check from host:

```powershell
curl http://localhost:8082/actuator/health
```

## 3) Prepare report folder

```powershell
New-Item -ItemType Directory -Force -Path .\security\zap\reports | Out-Null
```

## 4) Run baseline scan in Docker

```powershell
docker run --rm `
  --network cs301scroogeglobalbank_default `
  -v "${PWD}\security\zap\reports:/zap/wrk:rw" `
  ghcr.io/zaproxy/zaproxy:stable `
  zap-baseline.py `
  -t "http://client-service:8080" `
  -r "zap-baseline.html" `
  -J "zap-baseline.json" `
  -m 3 `
  -I
```

## 5) Get real Cognito tokens

Set OAuth values:

```powershell
$COGNITO_DOMAIN = "https://<your-domain>.auth.<region>.amazoncognito.com"
$CLIENT_ID = "<app-client-id>"
$CLIENT_SECRET = "<app-client-secret>"   # if client has a secret
```

Set user tokens from your real Hosted UI/app login flow:

```powershell
$AGENT_TOKEN = "<paste-real-agent-access-token>"
$ADMIN_TOKEN = "<paste-real-admin-access-token>"
```

## 6) Run authenticated scans in Docker

Use this helper:

```powershell
function Invoke-ZapWithToken {
  param(
    [string]$Name,
    [string]$Url,
    [string]$Token
  )
  $TS = Get-Date -Format "yyyyMMdd-HHmmss"
  $HTML = "zap-$Name-$TS.html"
  $JSON = "zap-$Name-$TS.json"
  $CFG = "-config replacer.full_list(0).description=auth -config replacer.full_list(0).enabled=true -config replacer.full_list(0).matchtype=REQ_HEADER -config replacer.full_list(0).matchstr=Authorization -config replacer.full_list(0).regex=false -config replacer.full_list(0).replacement=Bearer $Token"

  docker run --rm `
    --network cs301scroogeglobalbank_default `
    -v "${PWD}\security\zap\reports:/zap/wrk:rw" `
    ghcr.io/zaproxy/zaproxy:stable `
    zap-full-scan.py `
    -t "$Url" `
    -r "$HTML" `
    -J "$JSON" `
    -m 2 `
    -I `
    -z "$CFG"
}
```

Run scans against Docker-internal app URL:

```powershell
# Replace <clientId> with a real existing record visible to AGENT.
$CLIENT_ID_TO_SCAN = "<clientId>"
$ZAP_TARGET = "http://client-service:8080"

Invoke-ZapWithToken -Name "agent-clients-list" -Url "$ZAP_TARGET/api/v1/clients" -Token $AGENT_TOKEN
Invoke-ZapWithToken -Name "agent-client-by-id" -Url "$ZAP_TARGET/api/v1/clients/$CLIENT_ID_TO_SCAN" -Token $AGENT_TOKEN
Invoke-ZapWithToken -Name "agent-client-verify" -Url "$ZAP_TARGET/api/v1/clients/$CLIENT_ID_TO_SCAN/verify" -Token $AGENT_TOKEN
Invoke-ZapWithToken -Name "agent-client-export" -Url "$ZAP_TARGET/api/v1/clients/$CLIENT_ID_TO_SCAN/export" -Token $AGENT_TOKEN
Invoke-ZapWithToken -Name "admin-monitoring-test-email" -Url "$ZAP_TARGET/api/v1/monitoring/test-email" -Token $ADMIN_TOKEN
```

## 7) Reports

Reports are written to:

`security/zap/reports`

## Notes

- ZAP is DAST: it scans running HTTP endpoints, not Java source files directly.
- If your Compose project/network name changes, update `--network cs301scroogeglobalbank_default` accordingly.
