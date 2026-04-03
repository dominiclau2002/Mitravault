# GDPR Requirements

## Article 17 — Right to be Forgotten

Client requests deletion of all their data.

**Must delete:**

- Client profile (Aurora)
- All their accounts (Aurora)
- All their transactions (DynamoDB)
- KYC/verification docs (S3)
- All audit logs mentioning them (Log DynamoDB)

**Implementation:**

```
DELETE /api/v1/clients/{id}/gdpr
→ Returns 202 + erasureRequestId (async orchestration with retry/dead-letter)

GET /api/v1/clients/{id}/gdpr/{erasureRequestId}
→ Returns current erasure status and per-step progress
```

---

## Article 20 — Right to Data Portability

Client requests an export of all their data.

**Must provide:**

- Full client profile
- All account details
- All transaction history

**Implementation:**

```
GET /api/v1/clients/{id}/export
→ Returns ZIP: profile.json + transactions.csv + accounts.json
```

---

## Article 7 — Consent Withdrawal

Client withdraws consent for marketing emails.

**Must:**

- Stop sending marketing emails immediately
- Log the withdrawal (without PII)
- Honor immediately — no grace period

**Implementation:**

```
PATCH /api/v1/clients/{id}/consent
Body: { "marketing": false }
```

---

## Article 5 — Data Retention Limits

Data cannot be kept indefinitely. Retention schedule:

| Data                       | Retention                     | Action               |
| -------------------------- | ----------------------------- | -------------------- |
| Inactive client (2+ years) | 2 years                       | Archive or delete    |
| Transactions               | 7 years (banking law)         | Delete after 7 years |
| Audit logs                 | 1 year                        | Delete after 1 year  |
| KYC docs (S3)              | 5 years after account closure | Delete after 5 years |

**Implementation:**

- DynamoDB TTL attributes → auto-delete old records
- S3 lifecycle rules → auto-delete old files

---

## Article 5 — PII in Logs

Logs must not contain raw PII (Personally Identifiable Information).

**Bad:**

```
"Updated FirstName from John to Jane"
```

**Good:**

```
"Updated name_field from [hash123] to [hash456]"
```

**Implementation:**

- Hash or mask PII field values before writing to audit log
- Store field name only (e.g. `first_name`), not the raw value
- Do not log full credit card numbers or raw IPs

---

## Article 5 — Data Minimization

Only store what is necessary.

**Rules:**

- No unnecessary fields on client/user profiles
- Transaction data only from SFTP — no extras
- Do not store full credit card numbers
- Hash IPs in logs

---

## Article 33 — Breach Notification

If PII is exposed:

- Notify authorities within 72 hours
- Notify affected clients

**Implementation:**

- CloudWatch alarms → SNS → email alert if breach indicators detected
- Document the notification procedure
