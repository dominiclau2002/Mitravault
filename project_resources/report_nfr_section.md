# Non-Functional Requirements

## 1. Scalability / Performance

**Auto-scaling — Application Layer**
Amazon ECS on Fargate is configured with Application Auto Scaling for both the Account and Client services. Each service scales between 1 and 3 tasks based on CPU utilisation, with a target threshold of 75%. Scale-out and scale-in cooldown periods are configured to prevent thrashing during traffic spikes.

**Auto-scaling — Database Layer**
Amazon DynamoDB tables (Accounts, Logs, Users, Transactions, Transaction Outbox) are provisioned in on-demand (PAY_PER_REQUEST) mode, automatically absorbing write bursts from the SFTP ingestion pipeline without manual capacity planning.

**Load Balancing**
An Application Load Balancer (ALB) distributes incoming HTTPS traffic across ECS tasks using path-based routing. Separate target groups are maintained per service per availability zone, enabling canary-style deployments and granular health checking.

**Caching**
Two dedicated Amazon ElastiCache (Redis) clusters are deployed — one for the Account Service and one for the Client Service — to cache frequently accessed records and reduce read pressure on Aurora RDS. Both clusters use TLS in transit and KMS-encrypted storage at rest.

**Content Delivery**
The React frontend is served from Amazon S3 via Amazon CloudFront with a global edge network. Static assets (JS, CSS, images) are cached at the edge with a one-year TTL, reducing origin load and minimising latency for end users.

**Performance Testing Results**

| Test | Configuration | Result |
|---|---|---|
| Frontend Load Test | 50 users/sec, 1 min | ~2.7 RPS, 96.8% success, avg response 3.9s, avg latency 0.49s |
| Backend Load Test | 600 users ramping over 5 min | 0 failed requests, avg 84.9ms, median 59ms, P95 237ms; auto-scaled 1→2 tasks |
| Spike Test | 200 users at 50/sec for 30s | CPU spiked to 99%; CloudWatch alarm triggered SNS notification; no downtime |

---

## 2. Availability

**Multi-Availability Zone Deployment**
All application and data-tier components are deployed across two AWS Availability Zones (ap-southeast-1a and ap-southeast-1b). Public and private subnets are provisioned in each AZ, with a dedicated NAT Gateway per AZ to eliminate single points of failure for outbound traffic.

**ECS High Availability**
Each ECS service maintains a minimum of one task replica per AZ. The ALB performs continuous health checks and automatically deregisters unhealthy tasks, triggering ECS to launch replacements via the Fargate service scheduler.

**RDS Multi-AZ**
Amazon Aurora PostgreSQL is deployed as a Multi-AZ cluster with one writer instance in ap-southeast-1a and one reader instance in ap-southeast-1b. In the event of a primary failure, RDS performs automatic failover via DNS CNAME flip to the standby within approximately 30 seconds, with no manual intervention required.

**DynamoDB — Built-in Multi-AZ Availability**
Amazon DynamoDB is a fully managed, serverless service that replicates data across a minimum of three Availability Zones within the ap-southeast-1 region automatically. This replication is transparent — no configuration is required. In the event of an AZ failure, DynamoDB continues serving reads and writes from the remaining AZs with no downtime or failover action needed. All five DynamoDB tables in the system (Accounts, Logs, Users, Transactions, Transaction Outbox) inherit this availability guarantee by default.

**SQS — Built-in Regional Redundancy**
Amazon SQS is a fully managed message queuing service that stores messages redundantly across multiple AZs within the region. If an AZ becomes unavailable, messages remain accessible from the surviving AZs without any manual intervention. This makes SQS a reliable backbone for the audit logging pipeline and fraud notification workflow — even under partial infrastructure failures, no messages are lost and consumers continue processing normally.

**Lambda — Managed Compute Availability**
AWS Lambda automatically runs function instances across multiple AZs. If an invocation fails in one AZ, Lambda retries in another transparently. Combined with SQS event source mappings and EventBridge schedules, the transaction pipeline (SFTP Fetch, S3 Ingest, Fraud Detection, Logging, Email) continues operating without any AZ-level single point of failure.

**Backup and Restore**
AWS Backup is configured with a daily backup plan (02:00 UTC) covering Aurora RDS and all five DynamoDB tables, with a 30-day retention policy. Cross-region replication to ap-northeast-1 (Tokyo) runs every 6 hours for disaster recovery purposes. In-region, RDS transaction logs are captured every 5 minutes.

**RTO and RPO**

| Scenario | RTO | RPO |
|---|---|---|
| Single AZ failure (in-region) | < 5 minutes (automatic ECS/RDS failover) | 5 minutes (RDS transaction log interval) |
| Full regional failure (cross-region DR) | 12 hours (Terraform re-provisioning + CD pipeline) | 12 hours (cross-region backup cadence) |

**Availability Node Summary**

| Node | Redundancy | Config | Failure Detection | Failover |
|---|---|---|---|---|
| CloudFront | Horizontal | Active-Passive | Edge-managed | Automatic edge rerouting |
| ECS Microservices | Horizontal (Auto Scaling) | Active-Active | ALB health checks | Load balancer redistribution |
| RDS Multi-AZ | Multi-AZ with Standby | Active-Passive | Heartbeat monitoring | Automatic DNS failover |

---

## 3. Maintainability / Extensibility

**1. Infrastructure as Code (Terraform)**
All AWS resources are provisioned using Terraform, organised into two root modules: `global` (low-cost, always-running resources such as ECR and Cognito) and `prod` (on-demand resources such as ECS and RDS). A shared S3 backend with DynamoDB state locking enables safe concurrent collaboration across team members. Any team member can inspect, modify, or re-provision infrastructure from a clean state.

**2. Microservice Architecture**
The system is decomposed into six independently deployable services: User, Client, Account, Transaction, Logging, and Email. Each service owns its data store and exposes versioned REST APIs, ensuring that changes to one service do not require redeployment of others. Loose coupling is enforced through logical database separation — no service accesses another service's table directly.

**3. Tiered Architecture**
A three-tier architecture (Presentation, Application, Database) enforces unidirectional data flow. Modifications to the frontend do not affect backend services, and backend changes do not require schema migrations unless explicitly planned via Flyway.

**4. Asynchronous Integration via SQS**
Amazon SQS decouples audit logging from transactional workflows. New services can publish log events to the shared logging queue without any knowledge of the logging consumer. Dead Letter Queues (DLQs) capture failed messages for inspection without blocking the main queue.

**Backward Compatibility**
All REST APIs are designed to the OpenAPI standard and versioned under `/api/v1/`. New fields are added as optional to ensure existing clients continue functioning without modification.

**Integration Endpoints**

| Source | Destination | Protocol | Format | Mode |
|---|---|---|---|---|
| User Browser | Cognito | HTTPS | JSON | Synchronous |
| User Browser | CloudFront | HTTPS | HTML | Synchronous |
| CloudFront | S3 | HTTPS | HTML | Synchronous |
| CloudFront / Browser | ALB | HTTPS | JSON | Synchronous |
| ALB | ECS (Client Service) | HTTP | JSON | Synchronous |
| ALB | ECS (Account Service) | HTTP | JSON | Synchronous |
| ALB | Lambda (User Service) | HTTP | JSON | Synchronous |
| ALB | Lambda (Transaction Query) | HTTP | JSON | Synchronous |
| ALB | Lambda (Verification) | HTTP | JSON | Synchronous |
| ALB | Lambda (Audit Query) | HTTP | JSON | Synchronous |
| ECS Services | Aurora RDS | PostgreSQL Wire | Binary | Synchronous |
| RDS Primary | RDS Standby | Write-Ahead Log | Binary | Asynchronous |
| ECS Services | SQS (Logging Queue) | HTTPS | JSON | Asynchronous |
| SQS | Lambda (Logging) | HTTPS | JSON | Asynchronous |
| EventBridge | Lambda (SFTP Fetch) | HTTPS | JSON | Asynchronous |
| Lambda (SFTP Fetch) | SFTP Server (EC2) | SFTP | CSV | Synchronous |
| Lambda (S3 Ingest) | DynamoDB (Transactions) | HTTPS | JSON | Synchronous |
| Lambda (Fraud Detection) | SQS (Fraud Queue) | HTTPS | JSON | Asynchronous |
| SQS (Fraud Queue) | Lambda (Fraud AI Explainer) | HTTPS | JSON | Asynchronous |
| Lambda (Fraud AI Explainer) | AWS Bedrock (Claude Haiku) | HTTPS | JSON | Synchronous |
| Lambda (Email) | SES | HTTPS | JSON | Synchronous |
| SES | End User | SMTP | MIME | Asynchronous |

---

## 4. Consistency

**Strong Consistency — Relational Data**
Amazon Aurora PostgreSQL is used for all client profile and account data where ACID compliance is mandatory. Flyway manages schema migrations, ensuring the database schema is always in a known consistent state across deployments. All writes to client and account records are wrapped in transactions, guaranteeing atomicity and preventing partial updates.

**Eventual Consistency — Event-Driven Pipeline**
The transaction ingestion pipeline (SFTP Fetch → S3 Ingest → Fraud Detection → Logging) operates on an eventual consistency model. Amazon SQS provides at-least-once delivery guarantees. Consumers are designed to be idempotent — duplicate messages are safely processed without producing duplicate records.

**Reliable Event Publishing — Transactional Outbox Pattern**
To guarantee that transaction audit events are never silently dropped, the Transaction Service implements the Transactional Outbox Pattern. When a transaction is written to DynamoDB, an outbox record is written atomically in the same `TransactWriteItems` call. A scheduled Lambda (Outbox Poller) drains pending outbox entries and publishes them to the SQS logging queue, retrying up to five times before marking entries as permanently failed. This ensures at-least-once delivery even in the presence of transient SQS failures.

**Caching Consistency**
ElastiCache Redis caches are used for read acceleration. Cache entries are given explicit TTLs and invalidated on write, preventing stale reads from being served to users beyond the configured window.

---

## 5. Resiliency

**Dead Letter Queues (DLQs)**
All SQS queues are configured with Dead Letter Queues. Messages that fail processing after three consecutive attempts are moved to the DLQ, preventing poison messages from blocking the main queue. DLQ depth is monitored by CloudWatch alarms, which trigger SNS email notifications to the operations team for manual investigation.

**Lambda Retry and Permanent Error Handling**
The Fraud AI Explainer Lambda distinguishes between transient errors (re-raised to trigger SQS retry) and permanent errors (data not found, missing agent ID), which are routed to a dedicated permanent errors queue rather than retried indefinitely.

**Outbox Poller Retry**
The Transaction Outbox Poller retries failed SQS publish attempts up to five times with incremental attempt tracking in DynamoDB, providing resilience against transient SQS disruptions without manual intervention.

**ECS Automatic Task Replacement**
ECS service health checks detect unhealthy tasks and automatically replace them. The ALB deregisters failing targets before termination, ensuring in-flight requests are not dropped.

**RDS Automatic Failover**
Aurora RDS performs automatic Multi-AZ failover within approximately 30 seconds of detecting a primary instance failure, with no application-level changes required. The RDS endpoint DNS record is updated transparently.

**Fault Isolation**
Each microservice runs in its own ECS task with dedicated IAM roles and security groups. A failure in one service (e.g. the Email Lambda) does not cascade to other services. SQS acts as a buffer, absorbing spikes and decoupling producers from consumers.

---

## 6. Usability

**Role-Based User Interface**
The React frontend renders a differentiated experience based on the authenticated user's Cognito role. Agents see only their assigned clients and corresponding transaction histories. Admins see agent management dashboards and audit logs. Unauthorised routes are blocked client-side and enforced server-side.

**Transaction Globe Visualisation**
A 3D globe view (powered by CesiumJS) visualises international transaction flows for each client in real time. Inbound and outbound transactions are colour-coded by direction, and flagged transactions are highlighted by risk score, enabling agents to identify suspicious patterns at a glance.

**AI-Assisted Fraud Review**
When a transaction is flagged as suspicious, the Fraud AI Explainer Lambda generates a plain-English explanation using AWS Bedrock (Claude Haiku) and stores it directly on the transaction record. Agents reviewing flagged transactions see the AI explanation inline on the fraud review screen, reducing the cognitive overhead of interpreting raw risk scores and signals.

**Manual Testing**
The frontend was manually tested across key user flows including: login with MFA, client profile creation and update, account management, transaction history viewing, fraud alert review, and agent/admin user management. Access control was verified by testing each role against restricted routes.

**API Documentation**
Each service exposes an OpenAPI specification auto-generated by FastAPI (User Service) and SpringDoc (Java services), accessible at the `/docs` endpoint of each service. This provides a self-documenting API reference for developers and evaluators.

---

## 7. Observability

**Centralised Logging**
CloudWatch Log Groups are provisioned for all ten Lambda functions and two ECS services, with a 365-day retention period and KMS encryption. Structured log output enables filtering and querying via CloudWatch Log Insights.

**Metrics and Alarms**
Fifteen-plus CloudWatch alarms are configured across the full stack:

| Layer | Alarm |
|---|---|
| ECS | CPU > 80%, unhealthy host count > 0, task count != desired |
| ALB | 5xx error rate, target response time > 1s, unhealthy hosts |
| RDS | CPU > 80%, connection count threshold, storage > 90% |
| DynamoDB | System errors on read/write capacity |
| ElastiCache | Cache CPU > 80% |
| Lambda | Error count (Verification, Logging, User, Anomaly Detection, Email, Fraud AI Explainer) |
| SQS | Fraud queue depth, DLQ message count > 0, permanent errors queue > 0 |

**Alerting**
All CloudWatch alarms are connected to an SNS topic with email subscriptions for team members, delivering immediate notifications when any alarm breaches its threshold. During spike testing, the CPU alarm triggered and the SNS notification was confirmed delivered within seconds.

**Cost Anomaly Detection**
AWS Cost Anomaly Detection is configured with a service-level monitor ("Project-Budget") that continuously analyses spend across all AWS services using machine learning to detect unexpected cost increases. A team-wide subscription ("Team Alert") delivers daily email alerts to all seven developers when an anomaly exceeds both $1 in absolute impact and 5% above the expected baseline. This provides an early warning layer against runaway resource consumption, misconfigured autoscaling, or accidental infrastructure left running — separate from and complementary to the CloudWatch operational alarms.

**Audit Trail**
AWS CloudTrail is enabled across the region, logging all AWS API calls to an S3 bucket (365-day lifecycle retention). VPC Flow Logs capture all accepted and rejected network traffic across all subnets, retained for 365 days in CloudWatch Logs.

**Database Observability**
RDS Performance Insights and Enhanced Monitoring are enabled on the Aurora cluster, providing query-level performance data and OS-level metrics for proactive tuning and incident diagnosis.

---

## 8. Security

**Identity and Access Management**
User authentication is handled by Amazon Cognito, issuing signed JWT access tokens validated on every request by both the ALB and backend services. Three Cognito user groups enforce role-based access control: ROOT_ADMIN, ADMIN, and AGENT. Token validity is limited to one hour, with refresh tokens expiring after 30 days.

**Network Security**
All backend ECS services, Lambda functions, and RDS instances reside in private subnets with no public IP addresses. Inbound traffic to the ALB is restricted to the CloudFront managed prefix list (port 443 only). Security groups enforce service-to-service communication using group-to-group rules rather than CIDR blocks.

**Web Application Firewall**
AWS WAF is attached to the CloudFront distribution with managed rule sets covering SQL injection, cross-site scripting (XSS), and known bad inputs. Rate limiting rules protect against brute-force and volumetric attacks.

**Encryption**
Six customer-managed KMS keys provide at-rest encryption for S3, RDS, DynamoDB, ElastiCache, Secrets Manager, and CloudWatch Logs. All traffic is encrypted in transit using TLS. RDS enforces TLS connections via a parameter group (`rds.force_ssl=1`). ElastiCache uses both TLS and an AUTH token.

**Secrets Management**
All credentials (RDS master password, ElastiCache AUTH tokens, SFTP credentials) are stored in AWS Secrets Manager. ECS task roles retrieve secrets at runtime via IAM — no credentials are stored in environment variables or container images.

**Threat and Mitigation Summary**

| # | Asset | Threat | Mitigation |
|---|---|---|---|
| 1 | Cognito | Credential theft, weak password policy | Strong password policy, MFA, short token TTL, adaptive authentication |
| 2 | ALB | API abuse, MITM, brute force | JWT validation, TLS 1.2+, WAF, throttling |
| 3 | IAM | Privilege escalation via over-permissive roles | Least-privilege roles, no wildcards, IAM Access Analyzer |
| 4 | VPC | Lateral movement via flat network | Private subnets, NACLs, no public IPs on microservices |
| 5 | Security Groups | Unauthorised access via permissive inbound rules | SG-to-SG rules only, no 0.0.0.0/0, strict egress |
| 6 | ECS Fargate | Container breakout, poisoned images | Least-privilege task roles, ECR image scanning, no SSH |
| 7 | Lambda | Event injection, broad execution role | Validated payloads, scoped IAM roles, encrypted env vars |
| 8 | EventBridge | Poison messages, replay attacks | Event schema validation, DLQs, strict IAM on publishers |
| 9 | RDS | SQL injection, unauthorised DB access | Private subnet, ECS-only SG, encryption at rest and in transit |
| 10 | Secrets Manager | Credential leakage via plaintext secrets | Secrets Manager only, accessed via IAM task roles, rotation enabled |
| 11 | WAF | SQLi, XSS, bot abuse | Managed WAF rule groups, rate limiting, OWASP protections |

**GDPR Compliance**
- Article 17 (Right to be Forgotten): `DELETE /api/clients/{id}?reason=gdpr-request` cascades deletion across Aurora, DynamoDB, S3 (KYC docs), and audit logs.
- Article 20 (Data Portability): `GET /api/clients/{id}/export` returns a ZIP containing profile JSON, transactions CSV, and accounts JSON.
- Article 5 (Data Minimisation): PII field values are hashed before being written to audit logs. Raw PII is never stored in log records.
- All APIs are designed to the OpenAPI standard.

---

## 9. Durability

**Storage Replication**
Aurora RDS uses synchronous replication between the primary writer (ap-southeast-1a) and the standby reader (ap-southeast-1b), ensuring zero data loss on AZ-level failures. All five DynamoDB tables have Point-in-Time Recovery (PITR) enabled, allowing restoration to any second within the last 35 days.

**Backup Strategy**
AWS Backup runs daily at 02:00 UTC, creating recovery points for Aurora RDS and all DynamoDB tables with a 30-day retention window. Cross-region replication to ap-northeast-1 (Tokyo) runs every 6 hours, meeting the 12-hour cross-region RPO target.

**S3 Durability**
All five S3 buckets (SFTP, Documents, Frontend, ALB Logs, CloudFront Logs) have versioning enabled. S3 Standard provides 99.999999999% (11 nines) object durability through automatic redundancy across multiple AZs.

**Data Retention Policies**

| Data Type | Retention Period | Mechanism |
|---|---|---|
| Transactions | 7 years (banking regulation) | DynamoDB TTL |
| Audit logs | 1 year | DynamoDB TTL + CloudWatch log retention |
| KYC documents (S3) | 5 years after account closure | S3 lifecycle rule |
| ALB access logs | 30 days | S3 lifecycle rule |
| CloudFront logs | 365 days | S3 lifecycle rule |
| CloudTrail logs | 365 days | S3 lifecycle rule |
| CRM user accounts | Indefinite (managed via disable/delete endpoints) | No TTL — manual lifecycle |

---

## 10. Agility

**CI/CD Pipeline**
Seven GitHub Actions workflows automate the full build, test, and deployment lifecycle. On every pull request or push to main, the pipeline runs unit tests, builds Docker images, pushes to Amazon ECR, updates ECS task definitions, and performs post-deployment health checks. Lambda functions are packaged and deployed via S3 upload. Frontend assets are built with Vite and invalidated on CloudFront automatically.

**Environment Parity**
Three environments are maintained — Local (Docker Compose), Development (LocalStack), and Production (AWS) — using the same Docker images and Terraform modules. The same image tested locally is promoted to production without rebuilding, minimising environment-specific failures.

**Iterative Delivery**
The team adopted a feature-branch workflow with pull requests against main. Each feature was developed, reviewed, and merged independently, allowing parallel development across services without blocking other team members. Terraform plan/apply is scoped per module, enabling incremental infrastructure changes without full re-provisioning.

**Infrastructure Agility**
Terraform enables any team member to re-provision the full production environment from scratch within the RTO window of 12 hours. Global resources (ECR, Cognito) and production resources (ECS, RDS) are separated into distinct Terraform root modules to allow cost-efficient teardown of expensive resources between development cycles.

---

## 11. Architecture

**Layered Architecture**
The system follows a three-tier architecture: Presentation (React SPA on CloudFront/S3), Application (ECS microservices and Lambda functions behind ALB), and Database (Aurora RDS, DynamoDB, ElastiCache in private database subnets). Data flows unidirectionally from the presentation layer to the database layer, with no direct access between tiers.

**Cloud Native**
All components are fully managed AWS services — no self-managed EC2 instances are used for application workloads. ECS Fargate eliminates host management. Lambda provides serverless compute for event-driven workloads. DynamoDB and Aurora RDS provide managed, auto-scaling data stores. The system is deployable, scalable, and recoverable entirely through AWS APIs and Terraform.

**Microservice Architecture**
Six independently deployable microservices are organised by business domain:

| Service | Runtime | Deployment | Responsibility |
|---|---|---|---|
| User Service | Python / FastAPI | Lambda | CRM staff management, Cognito integration |
| Client Service | Java / Spring Boot | ECS Fargate | Client profile management, GDPR lifecycle |
| Account Service | Java / Spring Boot | ECS Fargate | Bank account management |
| Transaction Service | Java / Spring Boot | Lambda | SFTP ingestion, fraud detection, transaction queries |
| Logging Service | Python | Lambda | Audit log persistence to DynamoDB |
| Email Service | Python | Lambda | SES email delivery for notifications and fraud alerts |

**Architecture Diagram**
See Appendix for the full AWS architecture diagram.

---

## 12. Data Segregation

**Single-Region Deployment**
The entire CRM system is deployed exclusively in AWS ap-southeast-1 (Singapore). All client data, transaction records, audit logs, and user profiles are stored and processed within Singapore, aligning with the Monetary Authority of Singapore (MAS) data residency requirements and ensuring no cross-border data transfer for operational workloads.

**Service-Level Data Isolation**
Each microservice accesses only its own designated data store. IAM policies on Lambda execution roles and ECS task roles are scoped to specific DynamoDB table ARNs and RDS database identifiers, preventing any service from reading or writing to another service's data. There is no shared database or shared table between services.

**Cross-Region Backup — Data at Rest Only**
Cross-region replication to ap-northeast-1 (Tokyo) is used exclusively for disaster recovery backup purposes, not for operational data access. Recovery point data in Tokyo is encrypted at rest and is only accessed in the event of a full Singapore regional failure.

**VPC Isolation**
All data stores (Aurora RDS, DynamoDB, ElastiCache) are deployed in private database subnets with no internet gateway route. Access is restricted to application-tier security groups only, enforcing network-level data isolation in addition to IAM-level controls.

---

## 13. Automated Testing

**Unit Tests**
Unit tests are implemented across all backend services:

- **User Service (Python):** 35 unit tests covering JWT validation, repository operations, and all business logic including role-based access control, using `moto` to mock AWS services in-process.
- **Client Service (Java):** Unit tests covering SOAP endpoint handlers, Flyway migration validation, and service-layer business rules.
- **Account Service (Java):** Unit tests covering DynamoDB repository operations and account lifecycle logic.
- **Transaction Service (Java):** Unit tests covering CSV parsing, fraud signal detection (Z-score, velocity, geo-shift), and outbox pattern logic.

**Integration Tests**
Integration tests for the User Service run against a full Docker stack (DynamoDB Local + moto Cognito server), verifying end-to-end API behaviour including authentication, role enforcement, and database persistence without mocking.

**Automated Execution via CI/CD**
All unit and integration tests are executed automatically by GitHub Actions on every pull request and push to main. The pipeline fails and blocks merging if any test fails, preventing regressions from reaching production.

**Test Infrastructure**

| Service | Framework | AWS Mocking |
|---|---|---|
| User Service | pytest | moto (in-process) |
| Client Service | JUnit | LocalStack via Docker Compose |
| Account Service | JUnit | DynamoDB Local via Docker Compose |
| Transaction Service | JUnit | LocalStack via Docker Compose |

Test fixtures create isolated DynamoDB tables and Cognito pools per test run, ensuring tests are fully independent and repeatable.
