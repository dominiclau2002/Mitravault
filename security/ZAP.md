# OWASP ZAP (Local Docker, Real Cognito Token)

This guide is for local authenticated attack scans using:

- root [`docker-compose.yml`](/c:/Users/alvin/stoody/Projects/School%20Projects/CS301%20Scrooge%20Global%20Bank/docker-compose.yml)
- ZAP in Docker
- real Cognito access token copied from your browser

## 1) Start stack

```powershell
docker compose up -d --build
```

Quick health check:

```powershell
curl http://localhost:8082/actuator/health
```

## 2) Get your agent token from browser

In frontend devtools console:

```js
JSON.parse(localStorage.getItem('crm_auth') || '{}').token
```

Or print a PowerShell-ready assignment directly:

```js
(() => {
  const token = JSON.parse(localStorage.getItem('crm_auth') || '{}')?.token || localStorage.getItem('crm_token');
  if (!token) {
    console.error('No token found in localStorage (crm_auth/crm_token).');
    return;
  }
  console.log(`$AGENT_TOKEN = "${token}"`);
})();
```

Then in PowerShell:

```powershell
$AGENT_TOKEN = "<paste-real-agent-access-token>"
```

## 3) Run authenticated API-driven scan (aggressive)

Script: [`security/zap/run-zap-auth.ps1`](/c:/Users/alvin/stoody/Projects/School%20Projects/CS301%20Scrooge%20Global%20Bank/security/zap/run-zap-auth.ps1)

Run:

```powershell
.\security\zap\run-zap-auth.ps1 -AgentToken $AGENT_TOKEN
```

What this script does:

1. Checks app health at `http://localhost:8082`.
2. Checks Springdoc endpoint at `http://localhost:8082/v3/api-docs` using your bearer token.
3. Generates a run-specific OpenAPI JSON file with:
   - `servers.url` rewritten to `http://client-service:8080` (Docker-reachable target)
   - unique email/phone examples for better repeatability on write endpoints
4. Runs `zap-api-scan.py` against that generated OpenAPI file.
5. Injects `Authorization: Bearer <token>` into all ZAP requests.
6. Writes reports to `security/zap/reports`.

Useful flags:

```powershell
.\security\zap\run-zap-auth.ps1 `
  -AgentToken $AGENT_TOKEN `
  -MaxMinutes 5
```

## 4) Why earlier run scanned only 4 URLs

If you scan root only (`-t http://client-service:8080`), spider usually sees:

- `/`
- `/robots.txt`
- `/sitemap.xml`

It will not automatically discover protected API paths unless they are linked/discoverable.

For APIs, use OpenAPI-driven scanning (`zap-api-scan.py`) so ZAP has method/body-aware endpoint definitions.

## 5) Do you need OpenAPI support?

Yes. This setup uses Springdoc-generated OpenAPI from your running service.

Current endpoint:

- `http://localhost:8082/v3/api-docs` (host)
- `http://client-service:8080/v3/api-docs` (inside compose network)

Manual command equivalent:

```powershell
docker run --rm `
  --network cs301scroogeglobalbank_default `
  -v "${PWD}\security\zap\reports:/zap/wrk:rw" `
  ghcr.io/zaproxy/zaproxy:stable `
  zap-api-scan.py `
  -t "http://client-service:8080/v3/api-docs" `
  -f openapi `
  -r "zap-api.html" `
  -J "zap-api.json" `
  -z "-config replacer.full_list(0).description=auth -config replacer.full_list(0).enabled=true -config replacer.full_list(0).matchtype=REQ_HEADER -config replacer.full_list(0).matchstr=Authorization -config replacer.full_list(0).regex=false -config replacer.full_list(0).replacement=Bearer $AGENT_TOKEN"
```

Because this is spec-driven, coverage quality is much better than root crawling for JSON APIs.

## 6) Baseline vs full scan

- `zap-baseline.py`: passive checks only, quick, low impact.
- `zap-api-scan.py`: API-spec-driven active scan, better for REST method/body coverage.

For your local authenticated attack run, use API-driven scan.
