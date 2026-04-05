# OWASP Runtime API Checks (client)

- Total: 10
- Pass: 9
- Vulnerable: 0
- Fail: 1
- Error: 0

| owasp | check | role | method | path | expected | actual | result | reason |
|---|---|---|---|---|---|---|---|---|
| API1 | bola-cross-agent-read | agent2 | GET | /api/v1/clients/ | 403/404 | 404 | PASS | status matched expected |
| API2 | broken-auth-anon-list | anonymous | GET | /api/v1/clients | 401/403 | 401 | PASS | status matched expected |
| API3 | mass-assignment-verification-status-ignored | agent1 | POST | /api/v1/clients | 200/201/400 | 400 | PASS | status matched expected |
| API4 | resource-consumption-list-endpoint | agent1 | GET | /api/v1/clients | 200 | 200 | PASS | status matched expected |
| API5 | function-authz-admin-denied-clients-list | admin | GET | /api/v1/clients | 403 | 403 | PASS | status matched expected |
| API6 | business-flow-duplicate-email-blocked | agent1 | POST | /api/v1/clients | 400/409 | 400 | PASS | status matched expected |
| API7 | markup-payload-rejected | agent1 | POST | /api/v1/clients | 400/422 | 400 | PASS | status matched expected |
| API8 | security-header-nosniff-present | agent1 | GET | /api/v1/clients | 200 | 200 | FAIL | required header missing: X-Content-Type-Options |
| API9 | actuator-env-not-public | anonymous | GET | /actuator/env | 401/403/404 | 401 | PASS | status matched expected |
| API10 | error-response-no-stacktrace | agent1 | GET | /api/v1/clients/not-a-number | 400/404 | 400 | PASS | status matched expected |