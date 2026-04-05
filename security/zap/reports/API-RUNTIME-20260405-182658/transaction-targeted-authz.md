# Targeted Authz Checks (transaction)

- Total: 10
- Pass: 6
- Vulnerable: 3
- Fail: 1
- Error: 0

| check | intent | role | method | path | expected | actual | result |
|---|---|---|---|---|---|---|---|
| transactions-admin-anon | deny | anonymous | GET | /api/v1/transactions/admin?limit=1 | 401/403 | 401 | PASS |
| transactions-agent-anon | deny | anonymous | GET | /api/v1/transactions/agent | 401/403 | 401 | PASS |
| transactions-by-client-anon | deny | anonymous | GET | /api/v1/transactions?clientId=zap-client-20260405182721 | 401/403 | 200 | VULNERABLE |
| transactions-global-view-anon | deny | anonymous | GET | /api/v1/transactions/global-view?clientId=zap-client-20260405182721 | 401/403 | 200 | VULNERABLE |
| fraud-pending-anon | deny | anonymous | GET | /api/v1/fraud/pending | 401/403 | 200 | VULNERABLE |
| transactions-admin-admin | allow | admin | GET | /api/v1/transactions/admin?limit=1 | 200 | 200 | PASS |
| transactions-agent-admin | deny | admin | GET | /api/v1/transactions/agent | 403 | 403 | PASS |
| transactions-agent-agent1 | allow | agent1 | GET | /api/v1/transactions/agent | 200 | 200 | PASS |
| transactions-admin-agent1 | deny | agent1 | GET | /api/v1/transactions/admin?limit=1 | 403 | 403 | PASS |
| transactions-bola-agent1-cannot-read-agent2-id | deny | agent1 | GET | /api/v1/transactions/ | 403/404 | 500 | FAIL |