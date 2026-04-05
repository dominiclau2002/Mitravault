# OWASP Runtime API Checks (client)

- Total: 9
- Pass: 2
- Vulnerable: 0
- Fail: 7
- Error: 0

| owasp | check | role | method | path | expected | actual | result | reason |
|---|---|---|---|---|---|---|---|---|
| API1 | bola-cross-agent-read | agent2 | GET | /api/v1/clients/1 | 403/404 | 401 | FAIL | status did not match expected |
| API2 | broken-auth-anon-list | anonymous | GET | /api/v1/clients | 401/403 | 401 | PASS | status matched expected |
| API3 | mass-assignment-verification-status-ignored | agent1 | POST | /api/v1/clients | 200/201/400 | 401 | FAIL | status did not match expected |
| API4 | resource-consumption-list-endpoint | agent1 | GET | /api/v1/clients | 200 | 401 | FAIL | status did not match expected |
| API5 | function-authz-admin-denied-clients-list | admin | GET | /api/v1/clients | 403 | 401 | FAIL | status did not match expected |
| API7 | markup-payload-rejected | agent1 | POST | /api/v1/clients | 400/422 | 401 | FAIL | status did not match expected |
| API8 | security-header-nosniff-present | agent1 | GET | /api/v1/clients | 200 | 401 | FAIL | status did not match expected |
| API9 | actuator-env-not-public | anonymous | GET | /actuator/env | 401/403/404 | 401 | PASS | status matched expected |
| API10 | error-response-no-stacktrace | agent1 | GET | /api/v1/clients/not-a-number | 400/404 | 401 | FAIL | status did not match expected |