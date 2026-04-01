# Non-Functional Requirements — Status & Explanation

---

## 1. Rollback Mechanisms for Transaction Failures

**What it means:** If a multi-step operation fails partway through, the system must undo any partial changes so data doesn't end up in an inconsistent state. For example, if creating a client record succeeds but writing the audit log fails, the client record should be rolled back so the system never has a client without an audit trail.

### Already Implemented

- **`@Transactional` on all client service DB operations** — `ClientApplicationService.createClient()`, `updateClient()`, `deleteClient()`, `gdprDeleteClient()` etc. are all marked `@Transactional`. If any step within the method throws an exception, Spring automatically rolls back the entire database transaction. The change either fully commits or fully reverts.
- **`ClientReassignmentService.reassign()`** is `@Transactional` with the explicit comment: *"ensures that if any db operations fail, then the whole function fails collectively — enforce atomicity"*.
- **`LogService.log()`** uses `@Transactional(propagation = REQUIRES_NEW)` — it runs in its own independent transaction so a logging failure does not roll back the parent business operation.
- **Transactional Outbox Pattern** — the client and email outbox entries are written in the same DB transaction as the business data. If SQS is down, the outbox entry stays in Postgres and retried automatically. Data is never lost mid-flight.

### Not Implemented / Gaps

- **Transaction service has no `@Transactional`** — `TransactionService.createTransaction()` just calls `transactionRepository.save()` with no transaction boundary. Since it writes to DynamoDB (which does not support multi-item ACID transactions by default), you would need `TransactWriteItems` (DynamoDB Transactions API) for multi-table atomic writes.
- **No Saga / compensating actions for cross-service failures** — if account creation succeeds but the downstream audit log write fails, there is no compensating action (e.g., delete the account). The Outbox pattern partially mitigates this for the client service but is not applied everywhere.

---

## 2. Backup and Restore Strategy

**What it means:** Automated snapshots of your data so you can recover to a known good state after accidental deletion, data corruption, or a disaster. You should be able to answer: *"if our database was corrupted right now, what is the most recent data we could restore to, and how long would it take?"*

### Already Implemented

| Resource | Backup Mechanism | Retention |
|---|---|---|
| Aurora RDS | Automated daily backups | 7 days (dev), 30 days (prod) |
| Aurora RDS | Final snapshot on deletion | Enabled in prod (`skip_final_snapshot = false`) |
| Aurora RDS | Deletion protection | Enabled in prod |
| All 4 DynamoDB tables | Point-in-Time Recovery (PITR) | Any second in the last 35 days |
| All 4 DynamoDB tables | Deletion protection | Enabled |
| S3 (SFTP, documents, frontend) | Versioning | All object versions retained indefinitely |

### Not Implemented / Gaps

- **AWS Backup is in the architecture diagram but not in Terraform** — no `aws_backup_plan`, `aws_backup_vault`, or `aws_backup_selection` resources exist. AWS Backup provides a centralised policy-driven backup schedule, cross-region copy, and audit reports — important for compliance.
- **ElastiCache replicas are missing** — the architecture diagram shows Redis replica nodes in AZ1b for both Account and Client caches, but Terraform has `num_cache_clusters = 1`, `multi_az_enabled = false`. Cache loss is acceptable (services fall back to RDS/DynamoDB) but the diagram does not reflect reality.
- **No documented restore runbook** — the infrastructure for PITR and snapshots exists, but there is no written procedure for how to actually execute a restore. A 12-hour RTO requires someone to be able to do this under pressure.

### Suggested Action

Add an `aws_backup` Terraform module targeting the RDS cluster and DynamoDB tables with:
- Daily backups, 30-day retention
- A cross-region copy rule (e.g., `ap-southeast-2` as DR region)
- A backup vault with deletion protection

---

## 3. Backward Compatibility When Introducing New Features

**What it means:** When you change an API contract or database schema, existing consumers (the frontend, other microservices) must not break. You should be able to deploy a new version of a service without requiring all downstream consumers to update simultaneously.

### Already Implemented

- **Flyway database migrations** (client service) — schema changes are versioned and applied incrementally. The convention is to add new columns as nullable (additive, non-breaking) rather than dropping or renaming existing ones.
- **SOAP WSDL contracts** (client and account services) — adding optional elements to a WSDL is backward compatible. SOAP's strongly typed schema prevents silent breaking changes.

### Not Implemented / Gaps

- **No API versioning on REST endpoints** — the transaction service and user Lambda expose paths like `/transactions/...` with no version prefix. If a response field is renamed, the frontend breaks immediately. The standard fix is `/v1/transactions/...` → `/v2/transactions/...` so both can coexist during a transition period.
- **No contract tests enforced in CI** — `ClientControllerContractTest.java` exists but does not enforce a published schema that downstream consumers are validated against automatically.
- **DynamoDB has no migration framework** — DynamoDB is schemaless. If a new field is added to the `accounts` table, old records do not have it. Code that assumes the field exists will throw a NullPointerException or return incorrect data. You need to either backfill old records or write defensive code that handles the field being absent.

---

## 4. Eventual Consistency for Read-Heavy Systems

**What it means:** For reads where you do not need the absolute latest data (e.g., showing a client profile to an agent), you read from a cache or a read replica instead of the primary database. The data might be milliseconds stale but the load on your primary is dramatically reduced. This is the right tradeoff for read-heavy workloads.

### Already Implemented

- **Client Service — ElastiCache Redis cache** — client profile reads go through Redis first; only on a cache miss does it hit RDS. Tests exist: `ClientReadCacheCachingTest`, `ClientReadCacheRedisIntegrationTest`. This is eventual consistency in practice — the cache may be slightly behind the DB.
- **Aurora read replica** in AZ1b — read queries can be routed to the reader endpoint, which replicates from the writer with typically <100ms lag.
- **DynamoDB eventual consistency reads** — DynamoDB defaults to eventually consistent reads (cheaper and faster). This is already in effect unless code explicitly sets `ConsistentRead = true`.

### Not Implemented / Gaps

- **No ElastiCache replicas** — the architecture diagram shows replica nodes in AZ1b for both Account and Client Redis clusters, but Terraform has single-node clusters with no failover. If the single Redis node goes down, all reads fall through to the primary database until recovery.
- **Account service cache utilisation** — the account service has an ElastiCache cluster wired up in infrastructure but it is unclear whether the application code actually routes reads through Redis.

---

## 5. Disaster Recovery — RTO 12 Hours / RPO 12 Hours

**What it means:**
- **RTO (Recovery Time Objective):** The maximum time the system can be down. A 12-hour RTO means services must be restored within 12 hours of a failure.
- **RPO (Recovery Point Objective):** The maximum data loss acceptable. A 12-hour RPO means you may lose at most 12 hours of data in the worst case.

### Already Implemented

| Scenario | Coverage |
|---|---|
| Single AZ failure | Multi-AZ ECS (primary + standby tasks). ELB reroutes in seconds. RTO ≈ seconds. |
| Database corruption | Aurora PITR to any second in last 7–30 days. DynamoDB PITR to any second in last 35 days. RPO ≈ minutes. |
| Accidental S3 delete | S3 versioning on all key buckets. Recovery is immediate. |
| Security incident forensics | CloudTrail (365 days) + VPC Flow Logs (365 days). |

The existing setup **comfortably meets 12-hour RTO/RPO for single-AZ or single-service failures**.

### Not Implemented / Gaps

- **No cross-region failover** — all resources are in `ap-southeast-1`. A full AWS region outage would take the entire system down with no automatic failover. To meet a 12-hour RTO for a region-level disaster you would need: (a) cross-region snapshot copy (RDS + DynamoDB export to S3 in a second region), or (b) a warm standby with Route 53 health check failover routing.
- **No AWS Backup cross-region copy rule** — see point 2.
- **No tested DR runbook** — the infrastructure supports recovery, but no one has documented or rehearsed the steps: re-apply Terraform in a second region, restore RDS from snapshot, restore DynamoDB from PITR, redeploy Lambda + ECS. Without a runbook, a 12-hour RTO under incident pressure is optimistic.

---

## 6. Alerting for Proactive Issue Resolution

**What it means:** Rather than finding out a service is broken when a user reports it, you receive an automatic notification (email, Slack, PagerDuty) when something is degrading — ideally before users are impacted.

### Already Implemented

**15 CloudWatch alarms** are defined, all routing to an SNS topic:

| Category | Alarms |
|---|---|
| ECS | Account Service CPU > 80%, Client Service CPU > 80% |
| ALB | 5XX errors > 10 in 60s, Unhealthy targets >= 1 |
| Aurora RDS | CPU > 80%, Connections > 80 |
| DynamoDB | SystemErrors >= 1 (one alarm per table, 4 total) |
| ElastiCache | Account Redis CPU > 80% |
| SQS | Fraud queue depth > 100, Fraud DLQ received any message |
| Lambda | Verification errors >= 1, Anomaly Detection errors >= 1, Anomaly Detection p99 duration > 25s, Notification errors >= 1, Logging errors >= 5 |

### Not Implemented / Gaps

- **`alarm_email` must be set** — the SNS email subscription is conditional on `var.alarm_email != ""`. If this is not configured in `prod.tfvars`, no alert emails are ever sent.
- **No Slack or PagerDuty integration** — the code comments acknowledge this: *"Additional subscriptions (PagerDuty, Slack via Lambda) can be added later."* It has not been done.
- **No alarms for User Lambda, SFTP Fetch Lambda, or Email Lambda** — only 5 of the 9 Lambda functions have alarms. A broken User Lambda (login/authentication failure) would go completely undetected.
- **No latency alarms on ALB** — there are CPU and error alarms but no alarm on ALB target response time (e.g., P99 > 2s), which would catch slow degradation before it becomes outright errors.

---

## 7. Ensure Data Is Not Lost During System Failures or Updates

**What it means:** If a service crashes mid-write, a dependency (like SQS) is temporarily unavailable, or a deployment causes a brief restart, data that was in-flight at that moment should not be permanently dropped.

### Already Implemented

- **Transactional Outbox Pattern** (client service) — business data and the outbox event are written in the same DB transaction. If SQS is down, the message sits in Postgres and is retried with exponential backoff + jitter until it succeeds or is moved to the DLQ. Audit logs and emails are never lost due to temporary SQS unavailability.
- **SQS Dead-Letter Queues** — fraud notification DLQ, email notification DLQ, and reassignment DLQ are all configured. Failed messages are preserved after max retries rather than dropped.
- **DynamoDB Streams** (Transactions + Accounts tables) — if the Anomaly Detection Lambda fails to process a stream event, the record is retained on the stream and can be reprocessed. Stream records are retained for 24 hours by default.
- **ECS rolling deployments** — ECS does not terminate the old task until the new task passes health checks. There is no gap in request handling during a deploy.
- **S3 versioning** — object overwrites are recoverable.
- **DynamoDB deletion protection** — tables cannot be accidentally dropped.

### Not Implemented / Gaps

- **Transaction service has no outbox pattern** — if the transaction service writes to DynamoDB and then attempts to publish to SQS and that publish fails, the event is silently lost. There is no retry mechanism or DLQ for this path.
- **Logging SQS queue has no DLQ** — the `logging` SQS queue exists, but there is no dead-letter queue configured for it. If the Logging Lambda fails repeatedly on a message, that audit log entry is dropped after the visibility timeout expires.

---

## 8. Automated Testing in CI/CD

**What it means:** Yes, your understanding is correct — automated testing means tests that run automatically on every push or pull request, blocking a merge if tests fail. The goal is that no broken code can reach `main` without someone consciously overriding a failing gate.

### Already Implemented

| Service | Tests That Run in CI | Trigger |
|---|---|---|
| **account_service** | Full test suite (`./gradlew test`) with DynamoDB Local + cognito-simulator spun up via Docker Compose | Every push/PR touching `account_service/**` |
| **client service** | Unit tests (`com.scrooge.clientservice.unit.**`) in one job | Every push/PR touching `client/**` |
| **client service** | Integration tests (`com.scrooge.clientservice.integration.**`) with LocalStack via Docker Compose in a parallel job | Every push/PR touching `client/**` |
| **client service** | Docker image built and scanned with **Trivy** for CRITICAL/HIGH CVEs — build fails on unfixed vulnerabilities | After unit + integration tests pass |
| **client service** | Structural test changes (new/deleted test files, added/removed `@Test`) require `src/test/README.md` to be updated — enforced as a hard CI failure | Every push/PR |

The `build` job is gated on both `unit-tests` and `integration-tests` passing, so a broken build cannot proceed.

### Not Implemented / Gaps

- **Transaction service tests are never run in CI** — `TransactionServiceTest.java` exists but there is no GitHub Actions workflow for it. Tests pass locally (if you run them) but are never enforced automatically.
- **User service (Python Lambda) tests are never run in CI** — unit and integration tests exist under `user_service/tests/` but no workflow triggers them.
- **Deploy steps are commented out** — in `cicd.yml` (lines 92–131), the ECR push and ECS `update-service` commands are commented out. Tests run but a passing build does not automatically result in a deployment. Deployment is currently manual.
- **No end-to-end tests** — there are no tests that exercise the full request path: frontend → CloudFront → ALB → ECS → DynamoDB → Lambda → SQS. These would catch integration failures between services that unit and integration tests within a single service cannot.
