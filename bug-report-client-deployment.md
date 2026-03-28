# Bug Report: Client Service ECS Deployment Failures & Client Creation Bug

**Date:** 2026-03-28
**Branch:** `feature/user_lambda` / `main`
**Services affected:** `itsa-testing-setup-dev-client-primary`, `itsa-testing-setup-dev-client-secondary`
**Severity:** High — client creation is broken in production; new deployments cannot stabilise

---

## The Original Problem

When a CRM agent attempts to **create a new client** via the frontend (`https://crm.itsag1t2.com`), the
form submission fails silently or returns a garbled/incorrect `clientId`. In the browser network tab,
the `POST /api/v1/clients` request returns a **200 OK with HTML content** (the `index.html` page)
instead of a JSON response.

This is the symptom of a chain of underlying bugs described below.

---

## Root Cause Chain

```
Browser sends POST /api/v1/clients with Origin: https://crm.itsag1t2.com
        ↓
CloudFront routes /api/* → ALB → ECS client-service
        ↓
Client service CORS config rejects https://crm.itsag1t2.com → returns 403
        ↓
CloudFront custom_error_response: maps 403 → /index.html with HTTP 200
        ↓
Browser receives index.html (the React app) as the API response body
        ↓
Frontend JS parses the HTML string as a clientId → "failed to fetch" / broken behaviour
```

The browser never sees a real 403 — it receives a 200 with HTML, so no CORS error appears in the
console. This made the bug very hard to diagnose.

---

## Bug 1: Hardcoded CORS Origin (PRIMARY CAUSE of client creation failure)

**File:** `client/src/main/java/com/scrooge/clientservice/config/HttpSecurityConfig.java`

The allowed CORS origins list was hardcoded to `http://localhost:5173` (localhost only). Any request
from the production frontend (`https://crm.itsag1t2.com`) was silently rejected with a 403, which
CloudFront then mapped to the React app's `index.html`.

**Fix applied:**
- `allowedOrigins` is now read from the environment variable `CORS_ALLOWED_ORIGINS`
- Default value: `http://localhost:5173` (safe for local dev)
- Production value: `https://crm.itsag1t2.com` — injected into the ECS task via Terraform
- Terraform variable `cors_allowed_origins` added and wired through `main.tf` → compute module → ECS task env vars
- `prod.tfvars` sets `cors_allowed_origins = "https://crm.itsag1t2.com"`

This fix is **in the current Docker image (rev 51)** but has never successfully run due to the
deployment bugs below.

---

## Bug 2: Duplicate `management:` Key in `application.yml` (FIXED in PR #84)

**File:** `client/src/main/resources/application.yml`

While adding the CORS fix (PR #83), a new `management:` YAML block was added at the top of the file
without noticing there was already one at line 45. SnakeYAML strictly rejects duplicate top-level keys
and throws a parse error on startup, crashing the application before it can serve any requests.

**Error seen in ECS logs:**
```
found duplicate key management in 'reader', line 45, column 1: management:
org.yaml.snakeyaml.constructor.SafeConstructor.processDuplicateKeys(SafeConstructor.java:126)
```

This caused every deployment attempt from rev 49 onwards to crash with exit code 1 immediately on
startup.

**Fix applied (PR #84):** Both `management:` blocks merged into one valid YAML structure:

```yaml
management:
  endpoints:
    web:
      exposure:
        include: health,info
  endpoint:
    health:
      probes:
        enabled: true
  health:
    livenessstate:
      enabled: true
    readinessstate:
      enabled: true
    group:
      liveness:
        include: livenessState,ping
```

---

## Bug 3: ALB Health Check Path Including Redis (FIXED — AWS + Terraform)

**Context:** Once the YAML crash was fixed (PR #84), new tasks started booting successfully but were
still killed by the ALB.

The ALB target group health check was pointing to `/actuator/health`, which includes the **Redis health
contributor**. On a freshly launched ECS task, the Redis connection takes 10+ seconds to establish
(DNS resolution delay in the private subnet). The health check had a 5-second timeout, so every check
timed out during the startup window.

**Fix applied:**
- ALB health check path changed from `/actuator/health` → `/actuator/health/liveness`
- Timeout increased from 5s → 10s
- The liveness probe is configured in `application.yml` to only check `livenessState,ping`,
  explicitly excluding Redis and other external dependencies

**Note:** This is a correct permanent fix, not a workaround. The liveness probe should only answer
"is the JVM alive and the app running?" — not "are all external dependencies healthy?". If Redis goes
down, requests will fail (correct behaviour), but the ECS task itself should not be killed and
restarted, as that won't fix an external Redis outage.

---

## Bug 4: ECS Health Check Grace Period Too Short (PARTIALLY FIXED — needs PR merge)

**Context:** Even with the correct liveness path, new tasks were still being killed. The Spring Boot
client service takes approximately **130 seconds** to fully initialise (Flyway migrations, Hibernate
setup, Cognito JWKS prefetch). The grace period was only 120 seconds.

**ALB health check configuration:**
| Setting | Value |
|---|---|
| Path | `/actuator/health/liveness` |
| Interval | 30s |
| Timeout | 10s |
| Unhealthy threshold | 3 consecutive failures |
| Healthy threshold | 3 consecutive passes |

**Timeline of a failing deployment (grace period = 120s):**
```
T+0s    Task starts
T+120s  Grace period expires → ALB starts counting unhealthy checks
T+130s  Spring Boot finally ready — but ALB already accumulated 1–2 failures
T+160s  ALB reaches unhealthy threshold (3 × 30s interval) → task killed
```

**Fix applied:**
- Grace period updated from 120s → **240s** via `aws ecs update-service` (applied live on both
  client-primary and client-secondary)
- Formula: 130s startup + 3 × 30s health check cycles + 20s buffer = 240s
- Terraform updated in `infrastructure/terraform/modules/compute/main.tf` on branch
  `hotfix/fix-yaml-duplicate-key` — **needs to be merged to main** to prevent `terraform apply`
  from reverting it back to 120s

---

## Current State

| Resource | State |
|---|---|
| ECS all services | **Scaled to 0** (cost saving) |
| Aurora RDS cluster (`itsa-testing-setup-dev-aurora`) | **Stopped** (cost saving) |
| Client Docker image (ECR) | Rev 51 — contains all fixes (CORS + YAML + liveness config) |
| ALB health check path | `/actuator/health/liveness`, 10s timeout ✓ |
| ECS grace period (AWS live) | 240s ✓ |
| ECS grace period (Terraform) | 240s on branch `hotfix/fix-yaml-duplicate-key` — **pending merge** |

---

## What Needs to Be Done to Restore Service

### Step 1 — Merge the Terraform fix
Merge branch `hotfix/fix-yaml-duplicate-key` into `main`. This contains only one change:
`health_check_grace_period_seconds = 240` for both client ECS services in
`infrastructure/terraform/modules/compute/main.tf`. Without this, the next `terraform apply` will
revert the grace period to 120s and break deployments again.

### Step 2 — Start Aurora RDS
The client service cannot start without the database. Start the cluster and wait until status is
`available` before starting ECS.

```bash
aws rds start-db-cluster \
  --db-cluster-identifier itsa-testing-setup-dev-aurora \
  --profile itsa-g1t2 --region ap-southeast-1
```

Check status:
```bash
aws rds describe-db-clusters \
  --db-cluster-identifier itsa-testing-setup-dev-aurora \
  --profile itsa-g1t2 --region ap-southeast-1 \
  --query 'DBClusters[0].Status' --output text
```

### Step 3 — Scale ECS services back up

```bash
for svc in account-primary account-secondary client-primary client-secondary; do
  aws ecs update-service \
    --cluster itsa-testing-setup-dev-ecs-cluster \
    --service itsa-testing-setup-dev-${svc} \
    --desired-count 1 \
    --region ap-southeast-1 --profile itsa-g1t2 --no-cli-pager
done
```

### Step 4 — Monitor the deployment
With 240s grace period and the fixed rev 51 image, the expected timeline per task:

```
T+0s    Task starts
T+130s  Spring Boot fully initialised
T+130–220s  3 consecutive liveness health checks pass
T+220s  ALB marks task healthy; old rev 47 task begins draining
T+~6min Full rollover complete on both primary and secondary
```

Check deployment progress:
```bash
aws ecs describe-services \
  --cluster itsa-testing-setup-dev-ecs-cluster \
  --services itsa-testing-setup-dev-client-primary itsa-testing-setup-dev-client-secondary \
  --profile itsa-g1t2 --region ap-southeast-1 \
  --query 'services[*].{name:serviceName,running:runningCount,deployments:deployments[*].{status:status,desired:desiredCount,running:runningCount,failed:failedTasks}}' \
  --output json
```

A successful deployment looks like:
```json
{
  "deployments": [
    { "status": "PRIMARY", "desired": 1, "running": 1, "failed": 0 }
  ]
}
```

---

## Expected Behaviour After All Fixes Are Running

Once rev 51 is successfully deployed:

1. **Client creation works end-to-end.** `POST /api/v1/clients` from `https://crm.itsag1t2.com` is
   accepted by the client service. The CORS header `https://crm.itsag1t2.com` is now in the allowed
   origins list, so the request passes CORS validation and reaches the controller.

2. **Correct JSON response.** The API returns a proper `201 Created` with the new client's JSON
   payload. The frontend receives a valid `clientId` and navigates to the client detail page as
   expected.

3. **No more "failed to fetch" / garbled clientId.** The 403 → HTML redirect loop is broken.
   CloudFront's custom error mapping for 403 will only trigger for actual S3 access denied errors
   (e.g. unknown SPA routes), not for API calls.

4. **Stable rolling deployments.** Future CI/CD deployments will complete within ~6 minutes. New
   tasks will have 240 seconds of grace, enough for Spring Boot to start and pass 3 health checks
   before the ALB enforces the unhealthy threshold.

5. **Logout works.** The `/logout` route in the frontend now redirects to `/login` instead of
   returning a 404, so the Cognito post-logout redirect completes cleanly.

---

## Relevant Files Changed

| File | Change |
|---|---|
| `client/src/main/resources/application.yml` | Merged duplicate `management:` blocks; liveness probe config |
| `client/src/main/java/.../config/HttpSecurityConfig.java` | CORS origins read from `CORS_ALLOWED_ORIGINS` env var |
| `infrastructure/terraform/modules/compute/main.tf` | ALB health check → `/actuator/health/liveness`; grace period 120s → 240s |
| `infrastructure/terraform/modules/compute/variables.tf` | Added `cors_allowed_origins` variable |
| `infrastructure/terraform/main.tf` | Pass `cors_allowed_origins` to compute module |
| `infrastructure/terraform/variables.tf` | Added `cors_allowed_origins` variable |
| `infrastructure/terraform/environments/prod/prod.tfvars` | `cors_allowed_origins = "https://crm.itsag1t2.com"` |
| `frontend/src/routes/AppRouter.jsx` | Added `/logout` route → `/login` redirect |
