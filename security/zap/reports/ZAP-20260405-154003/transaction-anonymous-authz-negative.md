# Anonymous Authorization Negative Checks (transaction)

- Total: 5
- Pass: 0
- Vulnerable: 0
- Unexpected: 5

| check | method | path | expected | actual | result |
|---|---|---|---|---|---|
| transactions-by-client | GET | /api/v1/transactions?clientId=zap-client-20260405154250 | 401/403 | CURL_ERROR | UNEXPECTED |
| transaction-by-id | GET | /api/v1/transactions/dcde6f96-39f6-4eaf-861f-03c9ae10bd8f | 401/403 | CURL_ERROR | UNEXPECTED |
| transactions-global-view | GET | /api/v1/transactions/global-view?clientId=zap-client-20260405154250 | 401/403 | CURL_ERROR | UNEXPECTED |
| fraud-pending | GET | /api/v1/fraud/pending | 401/403 | CURL_ERROR | UNEXPECTED |
| transactions-admin | GET | /api/v1/transactions/admin?limit=1 | 401/403 | CURL_ERROR | UNEXPECTED |