# Security Scripts and ZAP Usage

Scripts are now under `security/scripts/`.
Reports remain under `security/zap/reports/`.

## Script layout

- `security/scripts/get-auth-token-playwright.ps1`
- `security/scripts/get-token-playwright.mjs`
- `security/scripts/recorded-login.spec.cjs`
- `security/scripts/run-api-runtime-checks.ps1` (non-ZAP runtime checks)
- `security/scripts/run-zap-auth.ps1` (ZAP authenticated OpenAPI scan)
- `security/scripts/run-zap-focused.ps1` (ZAP passive baseline)
- `security/scripts/run-security-suite.ps1` (orchestrator)

## Credentials and token flow

Local env variables (credentials):

- `AGENT1_USERNAME`
- `AGENT1_PASSWORD`
- `AGENT2_USERNAME`
- `AGENT2_PASSWORD`
- `ADMIN_USERNAME`
- `ADMIN_PASSWORD`

Runtime token env variables produced by Playwright:

- `AGENT1_TOKEN`
- `AGENT2_TOKEN`
- `ADMIN_TOKEN`

`run-security-suite.ps1` also sets `AGENT_TOKEN = AGENT1_TOKEN` for backward compatibility.

## Run all security scripts
**Note: The automatic token retrieval only works WITHOUT MFA. Otherwise it will have to be extracted from browser manually**

```powershell
.\security\scripts\run-security-suite.ps1 -Services all -EnvFile security/.env -HeadedLogin
```

Useful flags:

```powershell
# Skip browser token capture and use already-set token env vars
.\security\scripts\run-security-suite.ps1 -SkipTokenCapture

# Run only runtime checks
.\security\scripts\run-security-suite.ps1 -SkipZapAuth -SkipZapFocused

# Run only ZAP scripts
.\security\scripts\run-security-suite.ps1 -SkipRuntimeChecks
```

## Run individual scripts

Capture token for each account:

```powershell
.\security\scripts\get-auth-token-playwright.ps1 -Role agent1 -Username $env:AGENT1_USERNAME -Password $env:AGENT1_PASSWORD -Headed
.\security\scripts\get-auth-token-playwright.ps1 -Role agent2 -Username $env:AGENT2_USERNAME -Password $env:AGENT2_PASSWORD -Headed
.\security\scripts\get-auth-token-playwright.ps1 -Role admin  -Username $env:ADMIN_USERNAME  -Password $env:ADMIN_PASSWORD  -Headed
```

Runtime API checks:

```powershell
.\security\scripts\run-api-runtime-checks.ps1 -Services all -Agent1Token $env:AGENT1_TOKEN -Agent2Token $env:AGENT2_TOKEN -AdminToken $env:ADMIN_TOKEN
```

ZAP authenticated scan:

```powershell
.\security\scripts\run-zap-auth.ps1 -Services all -AgentToken $env:AGENT1_TOKEN -AdminToken $env:ADMIN_TOKEN
```

ZAP focused passive baseline:

```powershell
.\security\scripts\run-zap-focused.ps1 -Services all -BaselineMinutes 2
```

## Notes on runtime OWASP checks

- Checks are now output in API order (`API1` to `API10`).
- Client checks include explicit admin denial on `GET /api/v1/clients`.
- Transaction checks include cross-agent BOLA coverage when both agent tokens are present.
- Error-body assertions are case-insensitive to avoid false negatives when message casing differs.

## Module file types

- `.mjs`: ESM module (`import/export`)
- `.cjs`: CommonJS module (`require/module.exports`)

In this setup:

- `get-token-playwright.mjs` is ESM orchestrator.
- `recorded-login.spec.cjs` is CommonJS recorded login flow.
