# Non-Functional Requirements — Status & Explanation

---

## 1. Rollback Mechanisms for Transaction Failures

**What it means:** If a multi-step operation fails partway through, the system must undo any partial changes so data doesn't end up in an inconsistent state. For example, if creating a client record succeeds but writing the audit log fails, the client record should be rolled back so the system never has a client without an audit trail.

### Already Implemented

- **`@Transactional` on all client service DB operations** — `ClientApplicationService.createClient()`, `updateClient()`, `deleteClient()`, `gdprDeleteClient()` etc. are all marked `@Transactional`. If any step within the method throws an exception, Spring automatically rolls back the entire database transaction. The change either fully commits or fully reverts.
- **`ClientReassignmentService.reassign()`** is `@Transactional` with the explicit comment: _"ensures that if any db operations fail, then the whole function fails collectively — enforce atomicity"_.
- **`LogService.log()`** uses `@Transactional(propagation = REQUIRES_NEW)` — it runs in its own independent transaction so a logging failure does not roll back the parent business operation.
- **Transactional Outbox Pattern** — the client and email outbox entries are written in the same DB transaction as the business data. If SQS is down, the outbox entry stays in Postgres and retried automatically. Data is never lost mid-flight.

### Not Implemented / Gaps

- **Transaction service has no atomic write** — `TransactionService.createTransaction()` calls `transactionRepository.save()` with no transaction boundary. DynamoDB does not support multi-item ACID transactions by default. The fix would require using `TransactWriteItems` (DynamoDB Transactions API) to atomically write across tables, which is a significant restructure of the service.
- **No Saga / compensating actions for cross-service failures** — if account creation succeeds but the downstream audit log write fails, there is no compensating action (e.g., delete the account). The Outbox pattern partially mitigates this for the client service but is not applied everywhere. Implementing this properly requires a Saga orchestrator or choreography pattern across all services, which is a multi-sprint architectural change.

---

## 2. Backup and Restore Strategy

**What it means:** Automated snapshots of your data so you can recover to a known good state after accidental deletion, data corruption, or a disaster. You should be able to answer: _"if our database was corrupted right now, what is the most recent data we could restore to, and how long would it take?"_

### Already Implemented

| Resource                       | Backup Mechanism              | Retention                                       |
| ------------------------------ | ----------------------------- | ----------------------------------------------- |
| Aurora RDS                     | Automated daily backups       | 7 days (dev), 30 days (prod)                    |
| Aurora RDS                     | Final snapshot on deletion    | Enabled in prod (`skip_final_snapshot = false`) |
| Aurora RDS                     | Deletion protection           | Enabled in prod                                 |
| All 4 DynamoDB tables          | Point-in-Time Recovery (PITR) | Any second in the last 35 days                  |
| All 4 DynamoDB tables          | Deletion protection           | Enabled                                         |
| S3 (SFTP, documents, frontend) | Versioning                    | All object versions retained indefinitely       |

### Not Implemented / Gaps

- **AWS Backup is in the architecture diagram but not in Terraform** — no `aws_backup_plan`, `aws_backup_vault`, or `aws_backup_selection` resources exist. AWS Backup provides a centralised policy-driven backup schedule, cross-region copy, and audit reports — important for compliance.
- **No documented restore runbook** — the infrastructure for PITR and snapshots exists, but there is no written procedure for how to actually execute a restore. A 12-hour RTO requires someone to be able to do this under pressure without having to piece it together from AWS documentation.

### Suggested Action

Add an `aws_backup` Terraform module targeting the RDS cluster and DynamoDB tables with:

- Daily backups, 30-day retention
- A backup vault with deletion protection

---

## 3. Backward Compatibility When Introducing New Features

**What it means:** When you change an API contract or database schema, existing consumers (the frontend, other microservices) must not break. You should be able to deploy a new version of a service without requiring all downstream consumers to update simultaneously.

### Already Implemented

- **Flyway database migrations** (client service) — schema changes are versioned and applied incrementally. The convention is to add new columns as nullable (additive, non-breaking) rather than dropping or renaming existing ones.
- **SOAP WSDL contracts** (client and account services) — adding optional elements to a WSDL is backward compatible. SOAP's strongly typed schema prevents silent breaking changes.

### Not Implemented / Gaps

- **No API versioning on REST endpoints** — the transaction service and user Lambda expose paths like `/transactions/...` with no version prefix. If a response field is renamed, the frontend breaks immediately. The standard fix is `/v1/transactions/...` → `/v2/transactions/...` so both can coexist during a transition period. This change requires simultaneous updates to all frontend API calls and cannot be done safely without coordinating both sides.
- **No contract tests enforced in CI** — `ClientControllerContractTest.java` exists but does not enforce a published schema that downstream consumers are validated against automatically.
- **DynamoDB has no migration framework** — DynamoDB is schemaless. If a new field is added to the `accounts` table, old records do not have it. Code that assumes the field exists will throw a NullPointerException or return incorrect data. Mitigation is defensive null-handling in all model deserialization code, but no systematic framework enforces this.

---

## 4. Eventual Consistency for Read-Heavy Systems

**What it means:** For reads where you do not need the absolute latest data (e.g., showing a client profile to an agent), you read from a cache or a read replica instead of the primary database. The data might be milliseconds stale but the load on your primary is dramatically reduced. This is the right tradeoff for read-heavy workloads.

### Already Implemented

- **Client Service — ElastiCache Redis cache** — client profile reads go through Redis first; only on a cache miss does it hit RDS. Tests exist: `ClientReadCacheCachingTest`, `ClientReadCacheRedisIntegrationTest`. This is eventual consistency in practice — the cache may be slightly behind the DB.
- **Aurora read replica** in AZ1b — read queries can be routed to the reader endpoint, which replicates from the writer with typically <100ms lag.
- **DynamoDB eventual consistency reads** — DynamoDB defaults to eventually consistent reads (cheaper and faster). This is already in effect unless code explicitly sets `ConsistentRead = true`.

### Not Implemented / Gaps

- **Account service cache utilisation is unverified** — the account service has an ElastiCache cluster provisioned in Terraform, but it is unclear whether the application code actually routes reads through Redis or falls through to DynamoDB on every request. Needs a code review of the account service read path.

---

## 5. Disaster Recovery — RTO 12 Hours / RPO 12 Hours

**What it means:**

- **RTO (Recovery Time Objective):** The maximum time the system can be down. A 12-hour RTO means services must be restored within 12 hours of a failure.
- **RPO (Recovery Point Objective):** The maximum data loss acceptable. A 12-hour RPO means you may lose at most 12 hours of data in the worst case.

### Already Implemented

| Scenario                    | Coverage                                                                                                 |
| --------------------------- | -------------------------------------------------------------------------------------------------------- |
| Single AZ failure           | Multi-AZ ECS (primary + standby tasks). ELB reroutes in seconds. RTO ≈ seconds.                          |
| Database corruption         | Aurora PITR to any second in last 7–30 days. DynamoDB PITR to any second in last 35 days. RPO ≈ minutes. |
| Accidental S3 delete        | S3 versioning on all key buckets. Recovery is immediate.                                                 |
| Security incident forensics | CloudTrail (365 days) + VPC Flow Logs (365 days).                                                        |

The existing setup **comfortably meets 12-hour RTO/RPO for single-AZ or single-service failures**.

### Not In Scope

- **Cross-region failover** — all resources are in `ap-southeast-1`. A full regional AWS outage is possible in theory, but the redundancy argument has no natural end: even a multi-region setup cannot protect against a global AWS outage. The cost and complexity of a hot/warm standby in a second region is not justified given that the 12-hour RTO/RPO is already met for all realistic failure scenarios. This is an enterprise-grade concern beyond the scope of this project.

### Not Implemented / Gaps

- **No tested DR runbook** — the infrastructure supports recovery (PITR, snapshots, versioning), but the steps have never been documented or rehearsed. Without a written procedure, executing a restore under incident pressure within 12 hours is optimistic. A one-page runbook covering: re-apply Terraform, restore RDS from snapshot, restore DynamoDB from PITR, and redeploy Lambda + ECS would address this.

---

## 6. Alerting for Proactive Issue Resolution(skip this, email is enuf)

**What it means:** Rather than finding out a service is broken when a user reports it, you receive an automatic notification (email, Slack, PagerDuty) when something is degrading — ideally before users are impacted.

### Already Implemented

**22 CloudWatch alarms** are defined, all routing to an SNS topic with email subscriptions to each developer (`alarm_emails` in `dev.tfvars`):

| Category    | Alarms                                                                                                                                                                                  |
| ----------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| ECS         | Account Service CPU > 80%, Client Service CPU > 80%                                                                                                                                     |
| ALB         | 5XX errors > 10 in 60s, Unhealthy targets >= 1, Target response time p99 > 2s                                                                                                           |
| Aurora RDS  | CPU > 80%, Connections > 80                                                                                                                                                             |
| DynamoDB    | SystemErrors >= 1 (one alarm per table, 4 total)                                                                                                                                        |
| ElastiCache | Account Redis CPU > 80%                                                                                                                                                                 |
| SQS         | Fraud queue depth > 100, Fraud DLQ received any message, Logging DLQ received any message                                                                                               |
| Lambda      | Verification errors >= 1, Anomaly Detection errors >= 1, Anomaly Detection p99 duration > 25s, Fraud AI Explainer errors >= 1, Logging errors >= 5, User errors >= 1, Email errors >= 1 |

### Not Implemented / Gaps

- **No Slack or PagerDuty integration** — alerts go to developer emails only. For on-call scenarios where an engineer may not check email immediately, a webhook to a Slack channel or PagerDuty would provide faster response. This can be added as an additional SNS subscription pointing at an HTTPS endpoint.

---

## 7. Ensure Data Is Not Lost During System Failures or Updates

**What it means:** If a service crashes mid-write, a dependency (like SQS) is temporarily unavailable, or a deployment causes a brief restart, data that was in-flight at that moment should not be permanently dropped.

### Already Implemented

- **Transactional Outbox Pattern** (client service) — business data and the outbox event are written in the same DB transaction. If SQS is down, the message sits in Postgres and is retried with exponential backoff + jitter until it succeeds or is moved to the DLQ. Audit logs and emails are never lost due to temporary SQS unavailability.
- **SQS Dead-Letter Queues** — fraud notification DLQ, email notification DLQ, reassignment DLQ, and logging DLQ are all configured. Failed messages are preserved after max retries rather than dropped.
- **Logging DLQ alarm** — a CloudWatch alarm fires if any message lands in the logging DLQ, ensuring failed audit log entries are never silently lost.
- **DynamoDB Streams** (Transactions + Accounts tables) — if the Anomaly Detection Lambda fails to process a stream event, the record is retained on the stream and can be reprocessed. Stream records are retained for 24 hours by default.
- **ECS rolling deployments** — ECS does not terminate the old task until the new task passes health checks. There is no gap in request handling during a deploy.
- **S3 versioning** — object overwrites are recoverable.
- **DynamoDB deletion protection** — tables cannot be accidentally dropped.

### Not Implemented / Gaps

- **Transaction service has no outbox pattern** — the client service outbox works because Postgres supports ACID transactions: the business row and the outbox row are written in a single `BEGIN/COMMIT` so either both land or neither does. DynamoDB has no equivalent. Fixing this would require: (1) a new `transaction_outbox` DynamoDB table, (2) using `TransactWriteItems` to atomically write to both `transactions` and `transaction_outbox`, and (3) a new poller Lambda that reads from the outbox and publishes to SQS. That is a standalone feature, not a quick fix.

---

## 8. Automated Testing in CI/CD

**What it means:** Automated testing means tests that run automatically on every pull request, blocking a merge if tests fail. The goal is that no broken code can reach `main` without someone consciously overriding a failing gate. Tests are intentionally not re-run on push to `main` after merge — the PR already validated the code, so re-running on merge would only slow down deployments.

### Already Implemented

| Service                 | Tests That Run in CI                                                                                                                               | Trigger                                |
| ----------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------- |
| **account_service**     | Full test suite (`./gradlew test`) with DynamoDB Local + cognito-simulator spun up via Docker Compose                                              | Every PR touching `account_service/**` |
| **client service**      | Unit tests (`com.scrooge.clientservice.unit.**`) in one job                                                                                        | Every PR touching `client/**`          |
| **client service**      | Integration tests (`com.scrooge.clientservice.integration.**`) with LocalStack via Docker Compose in a parallel job                                | Every PR touching `client/**`          |
| **client service**      | Docker image built and scanned with **Trivy** for CRITICAL/HIGH CVEs — build fails on unfixed vulnerabilities                                      | After unit + integration tests pass    |
| **client service**      | Structural test changes (new/deleted test files, added/removed `@Test`) require `src/test/README.md` to be updated — enforced as a hard CI failure | Every PR                               |
| **transaction service** | Unit tests (`mvn test --batch-mode`) — pure Mockito mocks, no Docker needed                                                                        | Every PR touching `transaction/**`     |
| **user service**        | Unit tests (`pytest tests/unit`) with Python 3.12 and moto in-process — no Docker needed                                                           | Every PR touching `user-service/**`    |

### Not Implemented / Gaps

- **Deploy steps are commented out in `cicd.yml`** — the ECR push and ECS `update-service` commands are commented out (lines 92–131). Deployment is currently triggered separately via `deploy-ecs.yml` and `deploy-lambda.yml` on push to `main` after `security-gates` passes. This is functional but the account_service build job no longer gates deployment.
- **No end-to-end tests** — there are no tests that exercise the full request path: frontend → CloudFront → ALB → ECS → DynamoDB → Lambda → SQS. These would catch integration failures between services that unit and integration tests within a single service cannot detect.
