# OWASP Runtime API Checks (transaction)

- Total: 10
- Pass: 6
- Vulnerable: 1
- Fail: 3
- Error: 0

| owasp | check | role | method | path | expected | actual | result | reason |
|---|---|---|---|---|---|---|---|---|
| API1 | bola-cross-agent-transaction-id | agent1 | GET | /api/v1/transactions/ | 403/404 | 500 | FAIL | status did not match expected |
| API2 | broken-auth-admin-anon | anonymous | GET | /api/v1/transactions/admin?limit=1 | 401/403 | 401 | PASS | status matched expected |
| API3 | mass-assignment-server-fields-ignored | admin | POST | /api/v1/transactions | 200/201 | 201 | FAIL | response body missing expected text |
| API4 | resource-limit-high-does-not-500 | admin | GET | /api/v1/transactions/admin?limit=99999 | 200/400 | 200 | PASS | status matched expected |
| API5 | function-authz-agent-cannot-admin | agent1 | GET | /api/v1/transactions/admin?limit=1 | 403 | 403 | PASS | status matched expected |
| API6 | business-flow-agent-cannot-fraud-queue | agent1 | GET | /api/v1/fraud/pending | 401/403 | 200 | VULNERABLE | deny-intent check returned 2xx |
| API7 | url-like-clientid-does-not-500 | anonymous | POST | /api/v1/transactions | 200/201/400/401/403 | 201 | PASS | status matched expected |
| API8 | errors-are-sanitized | admin | GET | /api/v1/transactions/admin/legacy | 404/500 | 500 | FAIL | response body missing expected text |
| API9 | unknown-admin-route-not-2xx | admin | GET | /api/v1/transactions/admin/legacy | 404/500 | 500 | PASS | status matched expected |
| API10 | agent-route-binds-jwt | agent1 | GET | /api/v1/transactions/agent | 200 | 200 | PASS | status matched expected |