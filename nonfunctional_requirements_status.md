# Non-Functional Requirements — Status & Explanation

---

## 1. Rollback Mechanisms for Transaction Failures

**What it means:** If a multi-step operation fails partway through, the system must undo any partial changes so data doesn't end up in an inconsistent state. For example, if creating a client record succeeds but writing the audit log fails, the client record should be rolled back so the system never has a client without an audit trail.

### Already Implemented

- **`@Transactional` on client write operations** — `ClientApplicationService.createClient()`, `updateClient()`, and `deleteClient()` use transactional DB boundaries for local consistency. GDPR erasure now uses an asynchronous orchestrator with persisted job state and retries instead of a single synchronous transaction.
- **`ClientReassignmentService.reassign()`** is `@Transactional` with the explicit comment: _"ensures that if any db operations fail, then the whole function fails collectively — enforce atomicity"_.
- **`LogService.log()`** uses `@Transactional(propagation = REQUIRES_NEW)` — it runs in its own independent transaction so a logging failure does not roll back the parent business operation.
- **Transactional Outbox Pattern** — the client and email outbox entries are written in the same DB transaction as the business data. If SQS is down, the outbox entry stays in Postgres and retried automatically. Data is never lost mid-flight.

### Now Implemented

- **Transactional Outbox Pattern for transaction service** — `TransactionService.createTransaction()` now calls `transactionRepository.saveWithOutbox()`, which uses DynamoDB `TransactWriteItems` to atomically write the transaction record and an outbox entry to the `transaction_outbox` table in a single all-or-nothing operation. A new `OutboxPollerHandler` Lambda drains `PENDING` outbox entries to the SQS logging queue and marks them `PROCESSED`. If SQS is unavailable, entries remain `PENDING` and are retried on the next invocation (up to 5 attempts). The `transaction_outbox` table is provisioned in both `docker-compose.yml` (local dev) and via the `DYNAMODB_OUTBOX_TABLE_NAME` environment variable (prod).

### Not Implemented / Gaps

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

### Now Implemented

- **AWS Backup module** (`infrastructure/terraform/modules/backup/`) — `aws_backup_vault`, `aws_backup_plan`, and `aws_backup_selection` resources created via Terraform. Targets all 4 DynamoDB tables and the Aurora RDS cluster. Daily schedule at 02:00 UTC, 30-day retention. Recovery points encrypted with a dedicated customer-managed KMS key (`alias/itsa-testing-setup-dev-backup`). Verified working — manual on-demand backup job completed successfully.
- **Restore runbook documented** — `backup-runbook.md` at the project root covers: how to monitor backup jobs, trigger manual backups, restore DynamoDB tables, restore RDS Aurora, and expected RTO/RPO per scenario.

---

## 3. Backward Compatibility When Introducing New Features

**What it means:** When you change an API contract or database schema, existing consumers (the frontend, other microservices) must not break. You should be able to deploy a new version of a service without requiring all downstream consumers to update simultaneously.

### Already Implemented

- **Flyway database migrations** (client service) — schema changes are versioned and applied incrementally. The convention is to add new columns as nullable (additive, non-breaking) rather than dropping or renaming existing ones.
- **SOAP WSDL contracts** (client and account services) — adding optional elements to a WSDL is backward compatible. SOAP's strongly typed schema prevents silent breaking changes.

### Now Implemented

- **API versioning on all REST endpoints** — every REST service now exposes paths under a `/v1/` prefix. All 8 services/lambdas updated simultaneously: account service (`/api/v1/accounts`), client service (`/api/v1/clients`), transaction service (`/api/v1/transactions`, `/api/v1/fraud`), user service (`/api/v1/users`), audit-query lambda (`/api/v1/logs`, `/api/v1/clients/*/activity`). All frontend service files, Vite proxy config, Terraform ALB path-pattern rules, cross-service callers (`GdprService.java`, `audit-query-lambda/handler.py`), and integration tests updated in the same change. Old unversioned paths return 404.
- **OpenAPI specifications** — springdoc-openapi 2.8.3 added to transaction service (`pom.xml`). `@Tag`, `@Operation`, `@ApiResponses`, `@Parameter`, `@Schema` annotations added to all controllers and DTOs. Swagger UI accessible at `/swagger-ui.html`. FastAPI user service auto-generates OpenAPI from Pydantic models; all 11 routes annotated with tags, summaries, and error response schemas. Both services expose `/v3/api-docs`.

### Not Implemented / Gaps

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

### Now Implemented

- **DR runbook documented** — `backup-runbook.md` at the project root covers step-by-step restore procedures for DynamoDB and RDS, expected RTO/RPO per failure scenario, and where to find everything in the AWS Console.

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

### Now Implemented

- **Transactional Outbox Pattern for transaction service** — `TransactWriteItems` atomically writes to both `transactions` and `transaction_outbox` tables. The `OutboxPollerHandler` Lambda drains pending entries to SQS with retry logic. See Section 1 for full details.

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

---

## 9. Scalability / Performance [Mandatory]

**What it means:** The system must handle growing load — more agents, more clients, more transactions — without manual intervention. Auto-scaling handles traffic spikes automatically; load balancers distribute requests evenly; caches reduce pressure on databases; serverless components scale to zero when idle and up under load.

### Already Implemented

- **ECS Application Auto-Scaling** — `aws_appautoscaling_target` and `aws_appautoscaling_policy` resources are defined in `infrastructure/terraform/modules/compute/main.tf` for all 4 ECS service variants (Account/Client, primary/secondary). CPU target tracking policy at 70% triggers scale-out. Min capacity: 0–2 tasks; max capacity: 1–6 tasks (configurable per environment via `ecs_min_capacity` / `ecs_max_capacity` in tfvars).
- **Application Load Balancer** — ALB deployed with path-based routing, health checks, and targets spread across two availability zones. Distributes traffic evenly across ECS task instances.
- **DynamoDB on-demand billing** — all 4 tables use `billing_mode = "PAY_PER_REQUEST"`. DynamoDB auto-scales read/write capacity with zero pre-provisioning required (`data-layer/main.tf` lines 202, 296, 374, 414).
- **Lambda auto-scaling** — all Lambda functions (logging, fraud detection, fraud AI explainer, email, SFTP ingest, user service) scale automatically with concurrent invocations. No capacity management needed.
- **Client Service ElastiCache Redis cache** — client profile reads go through Redis first; DynamoDB/RDS hit only on cache miss. Verified by `ClientReadCacheCachingTest` and `ClientReadCacheRedisIntegrationTest`.
- **Aurora read replica** — reader instance in AZ1b can serve read traffic, offloading the writer instance.

### Not Implemented / Gaps

- **No load test results** — the briefing requires demonstrating resilience for a minimum of 100 concurrent agents with frontend latency under 5 seconds. No JMeter, Gatling, or k6 scripts exist, and no benchmark results are recorded anywhere in the repository.
- **Account service Redis utilisation unverified** — an ElastiCache cluster is provisioned for the account service in Terraform, but a code review of the account service read path has not confirmed whether reads actually go through Redis or fall through to DynamoDB on every request (also flagged in Section 4).

---

## 10. Security

**What it means:** The system must protect data and access at every layer — network, application, data store — and comply with relevant regulations (GDPR, PCI-DSS). All APIs should follow OpenAPI standards. PII must not appear in plain text in logs.

### Already Implemented

- **Zero Trust JWT validation** — every service validates the Bearer token on every request. No service trusts another caller without a valid, signed JWT. Enforced in client service (`JwtAuthenticationFilter`), account service (`CognitoJwtValidator`), transaction service, and user service (`jwt_validator.py`).
- **PII masking in logs** — `PiiMasker.java` (client service) applies field-aware masking before any client data reaches log output: names show first character only, emails mask local and domain parts, phone numbers show last 4 digits, date of birth is reduced to year only, postal code shows first 2 characters. Unrecognised fields are fully redacted.
- **Encryption at rest** — all data stores use customer-managed KMS keys: Aurora RDS (`kms_key_id`), all 4 DynamoDB tables, all S3 buckets (KMS except ALB logs which requires AES-256), ElastiCache clusters.
- **Encryption in transit** — ALB enforces HTTPS. ElastiCache clusters have `transit_encryption_enabled = true` with AUTH token. Internal service communication within the VPC uses TLS.
- **AWS WAF on CloudFront** — `aws_wafv2_web_acl` defined in `infrastructure/terraform/modules/cdn/main.tf` with AWS Common Rule Set, Known Bad Inputs rule group, and SQLi protection rule group. Associated with the CloudFront distribution to filter malicious requests before they reach the ALB.
- **VPC private subnet isolation** — ECS tasks and databases run in private subnets (`10.x.10-11.0/24` app, `10.x.20-21.0/24` db). Only the ALB is in public subnets. CloudFront prefix list whitelist (`security/main.tf`) prevents direct ALB access, bypassing WAF.
- **Cognito OAuth 2.0 + RBAC** — authentication delegated to Cognito. Group membership (`admin`, `agent`) controls access; enforced in every service's authorization layer.
- **CloudTrail audit logging** — 365-day retention, all API calls logged. Tamper-evident with log file validation.
- **Trivy CVE scanning in CI** — `client-service-ci.yml` and `cicd.yml` run Trivy on every PR. Build fails on unfixed HIGH/CRITICAL vulnerabilities.
- **GDPR right-to-erasure** — `DELETE /api/v1/clients/{clientId}/gdpr` returns `202 Accepted` and enqueues an erasure job. The orchestrator performs downstream deletion steps with retry/backoff and marks exhausted jobs as `DEAD_LETTER` for monitoring and remediation.

### Not Implemented / Gaps

- ~~**No OpenAPI specifications**~~ — **DONE.** Transaction service and user service now have full OpenAPI specs. See Section 3.
- **MFA / TOTP not implemented** — the briefing lists MFA as a good-to-have. Cognito supports TOTP but it is not configured or enforced in the user service or cognito-simulator. The MFA enrolment and verification flow is absent from both the backend and the frontend.
- **No formal penetration testing** — the briefing calls for regular security audits. No pen-test reports, OWASP ZAP configs, or scheduled audit processes are documented.

---

## 11. Usability(dont care for now)

**What it means:** The frontend must be intuitive for both admin and agent roles, covering all required Feature 1–4 workflows. Users should be able to accomplish tasks without training. Documentation and accessibility support are part of usability.

### Already Implemented

- **All Feature 1–4 pages present** — `frontend/src/routes/AppRouter.jsx` defines routes covering every required workflow: login / auth callback, admin dashboard, user management (`/admin/users`), client profile management (`/agent/clients`, `/clients/:clientId`), account details (`/accounts/:accountId`), transaction views (`/admin/transactions`, `/transactions`), and profile/settings pages.
- **Role-based UI** — `RequireAuth` and `RequireRole` HOCs enforce that admins and agents see only their respective pages. Agents cannot navigate to admin routes; admins have full visibility.
- **14 implemented pages** — `AdminDashboardPage`, `AdminUsersPage`, `AdminSettingsPage`, `AdminTransactionsPage`, `AgentDashboardPage`, `AgentManageClientsPage`, `ClientProfilePage`, `AccountDetailsPage`, `TransactionsPage`, `ProfilePage`, `HelpPage`, `LoginPage`, `AuthCallbackPage`, `NotFoundPage`.
- **Partial accessibility** — ARIA attributes implemented in key components: `ToastContext.jsx` uses `role="status"` and `aria-live="polite"` for notifications; `ClientList.jsx` uses `aria-label` for search, `aria-sort` on sortable columns, `aria-hidden` on decorative elements.
- **Tailwind CSS** — consistent styling across all pages via utility classes; responsive layout.

### Not Implemented / Gaps

- **No formal user documentation** — no user guide, admin handbook, or onboarding walkthrough exists. The `HelpPage` exists as a route but contains no substantive content. The briefing requires "comprehensive documentation and user guides".
- **Incomplete accessibility coverage** — ARIA attributes are applied to only a subset of components. Form inputs, modal dialogs, and navigation elements across the majority of pages have not been audited for WCAG compliance.
- **No user testing conducted** — the briefing requires user testing to identify and address usability issues. No usability test scripts, results, or feedback records exist in the repository.

---

## 13. Data Segregation(dont care for now)

**What it means:** Each country or legal entity should have its own data protection policy. Data belonging to one legal entity must not be accessible to or mixed with another. Ideally, each entity runs on its own isolated deployment.

### Already Implemented

- **Single-region, single-entity deployment** — the system is deployed exclusively in `ap-southeast-1` (Singapore), aligned with the project brief's focus on Singapore clients (`country = "Singapore"` in client validations). There is no mixing of data from different legal entities because only one entity is in scope.
- **Environment-level isolation** — separate `dev.tfvars` and `prod.tfvars` under `infrastructure/terraform/environments/` provide fully isolated dev and production stacks with separate resource naming, scaling configs, and retention policies.
- **Resource tagging** — all Terraform resources are tagged with `Name`, `Component`, `Environment`, and `CostCenter`, enabling cost attribution and access policy scoping per environment.
- **`country` field on Client entity** — the Client model stores a `country` field, providing the data attribute needed to enforce country-based filtering if required.

### Not Implemented / Gaps

- **No per-legal-entity isolation mechanism** — there is no tenant ID, country partition key, or row-level security policy in any data store. All clients, regardless of country, are stored in the same RDS schema and DynamoDB tables. If the system were expanded to multiple countries, there is no existing mechanism to enforce that an agent in one country cannot access clients from another.
- **Country field is stored but not enforced** — the `country` attribute exists on the Client entity but is not used in any query filter, access control check, or data partitioning logic.
- **No cross-region deployment capability** — the Terraform modules have no `region` variable to parameterise a second-region deployment. Replicating the stack to another AWS region for a different legal entity would require manual module duplication.
