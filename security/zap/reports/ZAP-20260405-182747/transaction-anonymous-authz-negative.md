# Anonymous Authorization Negative Checks (transaction)

- Total: 5
- Pass: 
- Vulnerable: 3
- Unexpected: 

| check | method | path | expected | actual | result |
|---|---|---|---|---|---|
| transactions-by-client | GET | /api/v1/transactions?clientId=zap-client-20260405182922 | 401/403 | 200 | VULNERABLE |
| transaction-by-id | GET | /api/v1/transactions/b6188535-d9e9-44c8-b59c-5869d8b52234 | 401/403 | 404 | UNEXPECTED |
| transactions-global-view | GET | /api/v1/transactions/global-view?clientId=zap-client-20260405182922 | 401/403 | 200 | VULNERABLE |
| fraud-pending | GET | /api/v1/fraud/pending | 401/403 | 200 | VULNERABLE |
| transactions-admin | GET | /api/v1/transactions/admin?limit=1 | 401/403 | 401 | PASS |