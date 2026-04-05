# Anonymous Authorization Negative Checks (transaction)

- Total: 5
- Pass: 5
- Vulnerable: 0
- Unexpected: 0

| check | method | path | expected | actual | result |
|---|---|---|---|---|---|
| transactions-by-client | GET | /api/v1/transactions?clientId=zap-client-20260405193635 | 401/403 | 401 | PASS |
| transaction-by-id | GET | /api/v1/transactions/3e6afa6d-fda3-4f41-a778-cfaf80348321 | 401/403 | 401 | PASS |
| transactions-global-view | GET | /api/v1/transactions/global-view?clientId=zap-client-20260405193635 | 401/403 | 401 | PASS |
| fraud-pending | GET | /api/v1/fraud/pending | 401/403 | 401 | PASS |
| transactions-admin | GET | /api/v1/transactions/admin?limit=1 | 401/403 | 401 | PASS |