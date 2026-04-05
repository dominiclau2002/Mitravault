# Targeted Authz Checks (client)

- Total: 5
- Pass: 5
- Vulnerable: 0
- Fail: 0
- Error: 0

| check | intent | role | method | path | expected | actual | result |
|---|---|---|---|---|---|---|---|
| clients-list-anon | deny | anonymous | GET | /api/v1/clients | 401/403 | 401 | PASS |
| clients-list-agent1 | allow | agent1 | GET | /api/v1/clients | 200 | 200 | PASS |
| clients-list-admin-denied | deny | admin | GET | /api/v1/clients | 403 | 403 | PASS |
| clients-bola-agent2-cannot-read-agent1 | deny | agent2 | GET | /api/v1/clients/ | 403/404 | 404 | PASS |
| clients-bola-agent1-cannot-read-agent2 | deny | agent1 | GET | /api/v1/clients/ | 403/404 | 404 | PASS |