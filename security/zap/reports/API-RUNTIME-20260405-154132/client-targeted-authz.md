# Targeted Authz Checks (client)

- Total: 1
- Pass: 1
- Vulnerable: 0
- Fail: 0
- Error: 0

| check | intent | role | method | path | expected | actual | result |
|---|---|---|---|---|---|---|---|
| clients-list-anon | deny | anonymous | GET | /api/v1/clients | 401/403 | 401 | PASS |