# Terraform Infrastructure — Scrooge Global Bank CRM

**Region:** `ap-southeast-1` (Singapore)
**Provider:** AWS (hashicorp/aws ~> 5.40)
**State Backend:** S3 + DynamoDB lock table

This directory contains the complete Infrastructure as Code for the Scrooge Global Bank CRM system — a cloud-native, zero-trust, event-driven platform built on AWS. The root module orchestrates twelve child modules that provision networking, identity, security, data, compute, serverless, CDN, observability, and backup layers.

---

## Table of Contents

1. [Architecture Overview](#architecture-overview)
2. [Module Index](#module-index)
3. [Root Module](#root-module)
4. [Modules](#modules)
   - [vpc-networking](#vpc-networking)
   - [auth](#auth)
   - [security](#security)
   - [data-layer](#data-layer)
   - [storage](#storage)
   - [serverless](#serverless)
   - [sftp-ec2](#sftp-ec2)
   - [sftp-pipeline](#sftp-pipeline)
   - [compute](#compute)
   - [cdn](#cdn)
   - [monitoring](#monitoring)
   - [backup](#backup)
5. [Cross-Module Dependency Graph](#cross-module-dependency-graph)
6. [Common Variables](#common-variables)
7. [Getting Started](#getting-started)

---

## Architecture Overview

```
Internet Users
     │
     ▼
[Route 53] ── A alias ──► [CloudFront Distribution]
                                 │
                    WAF Web ACL (us-east-1):
                      • AWSManagedRulesCommonRuleSet (OWASP Top 10)
                      • AWSManagedRulesKnownBadInputsRuleSet
                      • AWSManagedRulesSQLiRuleSet
                      • IPRateLimit (2000 req/5 min/IP)
                                 │
          ┌──────────────────────┴──────────────────────────┐
          │ path: /api/*                  path: /* (default) │
          ▼                                                  ▼
  [ALB Origin]                                   [S3 Frontend Bucket]
  api-origin.{domain} → ALB (HTTPS/443)         React SPA via OAC/SigV4
          │
          ▼
  [Application Load Balancer]   ◄── SG: ingress from CloudFront prefix list only
          │
          │  Path-based routing:
          ├──► /api/v1/accounts/*          → Account Service ECS
          ├──► /api/v1/clients/*/verify    → Verification Lambda
          ├──► /api/v1/clients/*           → Client Service ECS
          ├──► /api/v1/admin/*             → Client Service ECS
          ├──► /api/v1/monitoring/*        → Client Service ECS
          ├──► /api/v1/transactions/*      → Transaction Query Lambda
          ├──► /api/v1/fraud/*             → Transaction Query Lambda
          ├──► /api/v1/logs/*              → Audit Query Lambda
          ├──► /api/v1/clients/*/activity  → Audit Query Lambda
          └──► /api/v1/users/*             → User Lambda

EventBridge (schedules)
   ├──► sftp_fetch Lambda (rate 5 min) ──► SFTP EC2 (52.220.209.77:2222) ──► S3 SFTP Bucket
   ├──► s3_ingest Lambda (rate 5 min) ──► S3 SFTP Bucket ──► DynamoDB Transactions ──► EventBridge
   ├──► outbox_poller Lambda (rate 1 min) ──► DynamoDB Outbox ──► SQS Logging
   └──► anomaly_detection Lambda ◄── EventBridge (transaction-for-review event)
              │
              ▼
        SQS Fraud Notification ──► fraud_ai_explainer Lambda ──► Amazon Bedrock (Claude Haiku)
              │                                   │
              │                                   ▼
              │                        SQS Email Notifications ──► email Lambda ──► SES
              │
              └──► DynamoDB Transactions (write result)

Cognito (public endpoint) — JWT issued to browser on login; validated by every ECS/Lambda request
```

**Subnet Layout:**

| Subnet | AZ | Contents |
|---|---|---|
| `public-1` | ap-southeast-1a | NAT Gateway, ALB ENI |
| `public-2` | ap-southeast-1b | NAT Gateway, ALB ENI |
| `private-app-1` | ap-southeast-1a | ECS Account (primary), ECS Client (primary) |
| `private-app-2` | ap-southeast-1b | ECS Account (secondary), ECS Client (secondary) |
| `private-db-1` | ap-southeast-1a | Aurora RDS (writer), ElastiCache Account, ElastiCache Client |
| `private-db-2` | ap-southeast-1b | Aurora RDS (reader) |

**Module Instantiation Order** (as declared in `main.tf`):

| Order | Module | Reason |
|---|---|---|
| 1 | `vpc-networking` | No dependencies — network foundation |
| 1a | `sftp-ec2` | Optional (`count = var.enable_sftp_ec2 ? 1 : 0`); needs VPC only |
| 2 | `auth` | No dependencies — Cognito and SES are public AWS APIs |
| 3 | `security` | Requires VPC IDs (vpc-networking) and Cognito/SES ARNs (auth) |
| 4 | `data-layer` | Requires subnet IDs, SG IDs, and KMS ARNs (security) |
| 5 | `storage` | Requires KMS S3 ARN (security) |
| 6 | `serverless` | Requires KMS, DynamoDB, S3, Cognito from upstream modules |
| 7 | `sftp-pipeline` | Optional (Transfer Family); requires S3 SFTP bucket + KMS |
| 8 | `compute` | Requires everything upstream + SQS URLs (serverless) |
| 9 | `cdn` | Requires S3 frontend (storage) + ALB DNS (compute) |
| 10 | `monitoring` | Terminal consumer — depends on all compute outputs for alarm dimensions |
| 11 | `backup` | Terminal consumer — depends on data-layer ARNs only |

---

## Module Index

| Module | Path | Key AWS Services | Purpose |
|---|---|---|---|
| `vpc-networking` | `modules/vpc-networking` | VPC, Subnets, NAT GW, VPC Endpoints, NACLs | Network foundation and private egress |
| `auth` | `modules/auth` | Cognito, SES | Identity, RBAC, and transactional email |
| `security` | `modules/security` | KMS, IAM, Security Groups | Zero-trust perimeter — SGs, keys, roles |
| `data-layer` | `modules/data-layer` | Aurora PG, DynamoDB, ElastiCache, Secrets Manager | All persistent data stores |
| `storage` | `modules/storage` | S3 | Multi-tier object storage |
| `serverless` | `modules/serverless` | Lambda (11), SQS (9), EventBridge (4) | Event-driven processing pipeline |
| `sftp-ec2` | `modules/sftp-ec2` | EC2, EIP, Security Group | SFTP server (mock core banking mainframe) |
| `sftp-pipeline` | `modules/sftp-pipeline` | Transfer Family | Optional managed SFTP alternative (not active by default) |
| `compute` | `modules/compute` | ECS Fargate, ALB, ECR, Auto Scaling | Containerized application tier |
| `cdn` | `modules/cdn` | CloudFront, WAF, Route 53 | Global content delivery and WAF protection |
| `monitoring` | `modules/monitoring` | CloudTrail, CloudWatch, VPC Flow Logs, SNS | Observability and audit logging |
| `backup` | `modules/backup` | AWS Backup | Centralised backup policy for RDS + DynamoDB |

---

## Root Module

**Files:** `main.tf`, `variables.tf`, `outputs.tf`, `locals.tf`, `provider.tf`

The root module acts as the orchestration layer. Beyond invoking child modules, it owns two resource groups that cannot live in child modules due to provider or circular-dependency constraints:

### ACM Certificates

| Certificate | Provider | Purpose |
|---|---|---|
| `aws_acm_certificate.cloudfront` | `aws.us_east_1` | CloudFront HTTPS — must be in us-east-1 (CloudFront requirement) |
| `aws_acm_certificate.alb` | `aws` (ap-southeast-1) | ALB HTTPS listener — same region as ALB |

Both certificates use DNS validation. Validation CNAME records are written to Route 53 via `aws_route53_record.acm_validation`. `aws_acm_certificate_validation` resources block until DNS propagation confirms issuance before the ARNs are passed to the `cdn` and `compute` modules.

Both certificates are created only when `var.domain_name != ""`. Omitting `domain_name` (the default) skips all ACM and Route 53 resources and operates CloudFront on its default `*.cloudfront.net` certificate.

### Route 53

`data.aws_route53_zone.main` looks up the hosted zone by `route53_zone_name` (or falls back to `domain_name`). The zone ID is passed to the `cdn` module for alias record creation. Three alias records are created: apex (`itsag1t2.com`), `www`, and `api-origin` (points directly to the ALB — used as CloudFront's API origin).

### Providers

Two AWS provider aliases are configured in `provider.tf`:
- `aws` — default, ap-southeast-1
- `aws.us_east_1` — alias, us-east-1 (required for CloudFront ACM cert and WAF Web ACL)

---

## Modules

---

### vpc-networking

**Path:** `modules/vpc-networking/`

Establishes the multi-AZ network foundation. Creates one VPC spanning two availability zones with three subnet tiers (public, private-app, private-db), dual NAT Gateways for AZ-local egress, four VPC endpoints for private connectivity to AWS services, and three-tier NACLs for stateless perimeter defence. Intentionally omits VPC endpoints for DynamoDB, SQS, Cognito, CloudWatch, and Bedrock — these services route via NAT Gateway by architectural decision.

#### Resources

| Resource Type | Logical Name | Purpose |
|---|---|---|
| `aws_vpc` | `main` | VPC with DNS hostnames/support enabled |
| `aws_internet_gateway` | `main` | Internet egress for public subnets |
| `aws_subnet` | `public_1` | Primary public subnet (AZ-1a) — ALB + NAT Gateway |
| `aws_subnet` | `public_2` | Standby public subnet (AZ-1b) — ALB + NAT Gateway |
| `aws_subnet` | `private_app_1` | Primary private app subnet (AZ-1a) — ECS tasks |
| `aws_subnet` | `private_app_2` | Standby private app subnet (AZ-1b) — ECS tasks |
| `aws_subnet` | `private_db_1` | Primary private DB subnet (AZ-1a) — RDS, ElastiCache |
| `aws_subnet` | `private_db_2` | Standby private DB subnet (AZ-1b) — RDS |
| `aws_eip` | `nat_primary` | Elastic IP for primary NAT Gateway (AZ-1a) |
| `aws_eip` | `nat_standby` | Elastic IP for standby NAT Gateway (AZ-1b) |
| `aws_nat_gateway` | `primary` | NAT Gateway in public_1 — AZ-1a private subnet egress |
| `aws_nat_gateway` | `standby` | NAT Gateway in public_2 — AZ-1b private subnet egress |
| `aws_route_table` | `public` | Default route via IGW (0.0.0.0/0) |
| `aws_route_table` | `private_primary` | Default route via primary NAT (AZ-1a) |
| `aws_route_table` | `private_standby` | Default route via standby NAT (AZ-1b) |
| `aws_route_table_association` | `public_primary/standby` | Attach public RTB to both public subnets |
| `aws_route_table_association` | `private_app/db_primary/standby` | Attach private RTBs to app and DB subnets per AZ |
| `aws_vpc_endpoint` | `secretsmanager` | PrivateLink interface endpoint in private-app subnets; private DNS enabled |
| `aws_vpc_endpoint` | `ecr_dkr` | PrivateLink interface endpoint for ECR image manifest pulls |
| `aws_vpc_endpoint` | `ecr_api` | PrivateLink interface endpoint for ECR authentication |
| `aws_vpc_endpoint` | `s3` | Gateway endpoint — injected into private route tables (no ENI, no cost) |
| `aws_network_acl` | `public` | Stateless NACL: allows 80/443 inbound from internet; app_port to private-app tier |
| `aws_network_acl` | `private_app` | Stateless NACL: allows app_port from public tier; 5432/6379 to db tier |
| `aws_network_acl` | `private_db` | Stateless NACL: allows 5432/6379 from app tier; Aurora replication |

#### Inputs

| Name | Type | Required | Description |
|---|---|---|---|
| `aws_region` | `string` | Yes | AWS region (e.g. `ap-southeast-1`) |
| `project_name` | `string` | Yes | Resource naming prefix |
| `environment` | `string` | Yes | `dev` or `prod` |
| `vpc_cidr` | `string` | Yes | VPC CIDR block (`10.0.0.0/16` dev, `10.1.0.0/16` prod) |
| `availability_zones` | `list(string)` | Yes | Exactly 2 AZs (e.g. `["ap-southeast-1a", "ap-southeast-1b"]`) |
| `public_subnet_cidrs` | `list(string)` | Yes | 2 public subnet CIDRs |
| `private_app_subnet_cidrs` | `list(string)` | Yes | 2 private app subnet CIDRs |
| `private_db_subnet_cidrs` | `list(string)` | Yes | 2 private DB subnet CIDRs |

#### Outputs

| Name | Description | Consumed By |
|---|---|---|
| `vpc_id` | VPC ID | security, compute, monitoring, sftp-ec2 |
| `vpc_cidr` | VPC CIDR block | security |
| `public_subnet_1_id` / `public_subnet_2_id` | Public subnet IDs (AZ-1a/1b) | compute (ALB), sftp-ec2 |
| `private_app_subnet_1_id` / `private_app_subnet_2_id` | Private app subnet IDs | compute (ECS) |
| `private_db_subnet_1_id` / `private_db_subnet_2_id` | Private DB subnet IDs | data-layer |
| `secretsmanager_endpoint_id` | Secrets Manager VPC endpoint ID | security (SG association) |
| `ecr_dkr_endpoint_id` | ECR DKR VPC endpoint ID | security (SG association) |
| `ecr_api_endpoint_id` | ECR API VPC endpoint ID | security (SG association) |
| `s3_endpoint_id` | S3 gateway endpoint ID | — |

#### Design Notes

- **Circular dependency avoidance:** Interface VPC endpoints (`secretsmanager`, `ecr_dkr`, `ecr_api`) are created here *without* security group IDs. The **security** module attaches SGs via separate `aws_vpc_endpoint_security_group_association` resources.
- **Dual NAT Gateways:** One NAT per AZ ensures private subnet traffic from AZ-1b does not cross AZ boundaries (cost and latency).
- **3-tier NACLs:** Stateless NACL enforcement at each subnet boundary provides defence-in-depth alongside stateful security groups.
- **Deliberate omissions:** DynamoDB, SQS, Cognito, CloudWatch Logs, Bedrock, and EventBridge do *not* have VPC endpoints. These services route via NAT Gateway. Do not add endpoints for these services without re-evaluating route table and security group configurations.

---

### auth

**Path:** `modules/auth/`

Manages the OAuth 2.0 identity layer with AWS Cognito and SES. Creates a Cognito User Pool with TOTP MFA (prod) / MFA off (dev), email-based sign-in, three RBAC groups (ROOT_ADMIN/ADMIN/AGENT), two app clients (SPA + k6 load test), and a verified SES email identity. This module has no dependencies on other modules.

#### Resources

| Resource Type | Logical Name | Purpose |
|---|---|---|
| `aws_cognito_user_pool` | `main` | Identity store — TOTP MFA (prod), SRP password policy, email sign-in |
| `aws_cognito_user_pool_domain` | `main` | Hosted UI domain for OAuth 2.0 Authorization Code flow |
| `aws_cognito_user_pool_client` | `main` | Public SPA app client — PKCE, no client secret |
| `aws_cognito_user_pool_client` | `k6` | Private app client — ALLOW_USER_PASSWORD_AUTH for k6 load testing |
| `aws_cognito_user_group` | `root_admin` | ROOT_ADMIN RBAC group (full system access) |
| `aws_cognito_user_group` | `admin` | ADMIN RBAC group |
| `aws_cognito_user_group` | `agent` | AGENT RBAC group (client and account management) |
| `aws_ses_email_identity` | `sender` | Verified sender identity for Verification and Email Lambdas |

#### Inputs

| Name | Type | Required | Default | Description |
|---|---|---|---|---|
| `aws_region` | `string` | Yes | — | AWS region for ARN construction |
| `project_name` | `string` | Yes | — | Resource naming prefix |
| `environment` | `string` | Yes | — | `dev` or `prod` |
| `cognito_domain_prefix` | `string` | No | `null` | Hosted UI domain prefix — globally unique across all AWS accounts |
| `callback_urls` | `list(string)` | Yes | — | OAuth 2.0 callback URLs |
| `logout_urls` | `list(string)` | Yes | — | OAuth 2.0 logout redirect URLs |
| `ses_sender_email` | `string` | Yes | — | Email address to verify as SES sender identity |

#### Outputs

| Name | Description | Consumed By |
|---|---|---|
| `cognito_user_pool_id` | User pool ID | serverless (Lambda env vars), compute (ECS env vars) |
| `cognito_user_pool_arn` | Full user pool ARN | security (IAM policy scoping) |
| `cognito_client_id` | SPA app client ID | cdn (frontend config) |
| `ses_identity_arn` | Constructed SES sender ARN | security (IAM policy for Lambda) |

#### Design Notes

- **MFA per environment:** `mfa_configuration = "OFF"` in dev for ease of testing; `"ON"` with TOTP only in prod. No SNS SMS spend.
- **PKCE Authorization Code flow:** `generate_secret = false` for the SPA client. The k6 client uses `ALLOW_USER_PASSWORD_AUTH` for non-interactive load test authentication.
- **RBAC via JWT claims:** Groups appear as the `cognito:groups` claim in access tokens. ECS services and Lambdas validate this claim on every request.
- **Manual step after first apply:** The SES email identity requires one-time manual verification. Check the inbox of `ses_sender_email` and click the verification link.

---

### security

**Path:** `modules/security/`

The zero-trust perimeter module. Creates all security groups defining the network policy, six customer-managed KMS keys for encryption at rest, and IAM roles for ECS services and all Lambda functions.

#### Resources

**Security Groups (10):**

| SG | Logical Name | Ingress | Egress |
|---|---|---|---|
| ALB | `alb` | HTTP 80 + HTTPS 443 from CloudFront prefix list only | App port to 4x ECS SGs |
| ECS Account Primary | `ecs_account_primary` | App port from ALB | Redis 6379, Secrets Manager 443, NAT 443 |
| ECS Account Secondary | `ecs_account_secondary` | App port from ALB | Same as primary |
| ECS Client Primary | `ecs_client_primary` | App port from ALB | RDS 5432, Redis 6379, Secrets Manager 443, NAT 443 |
| ECS Client Secondary | `ecs_client_secondary` | App port from ALB | Same as primary |
| RDS Primary | `rds_primary` | PG 5432 from both Client ECS SGs | None |
| ElastiCache Account | `elasticache_account` | Redis 6379 from both Account ECS SGs | None |
| ElastiCache Client | `elasticache_client` | Redis 6379 from both Client ECS SGs | None |
| Secrets Manager Endpoint | `secretsmanager_endpoint` | HTTPS 443 from all 4 ECS SGs | None |
| ECR Endpoint (shared) | `ecr_endpoint` | HTTPS 443 from all 4 ECS SGs | None |

**KMS Keys (6 + 6 aliases):**

| Key | Alias | Service Principal | Used For |
|---|---|---|---|
| `kms_rds` | `alias/…-kms-rds` | `rds.amazonaws.com` | Aurora cluster + Performance Insights |
| `kms_dynamodb` | `alias/…-kms-dynamodb` | `dynamodb.amazonaws.com` | All 5 DynamoDB tables |
| `kms_elasticache` | `alias/…-kms-elasticache` | `elasticache.amazonaws.com` | Both Redis clusters |
| `kms_s3` | `alias/…-kms-s3` | `cloudtrail.amazonaws.com` | SFTP bucket, Documents bucket, Frontend bucket |
| `kms_secrets_manager` | `alias/…-kms-secrets-manager` | `secretsmanager.amazonaws.com` | All Secrets Manager secrets |
| `kms_cloudwatch` | `alias/…-kms-cloudwatch` | `logs.ap-southeast-1.amazonaws.com`, `sns.amazonaws.com` | CloudWatch Log Groups + SNS topic |

All keys: 30-day deletion window, annual key rotation enabled, root account retains full `kms:*`.

**IAM Roles (ECS — 4, Lambda — 11+):**

| Role | Trust | Key Permissions |
|---|---|---|
| `ecs_execution_role_account` | ecs-tasks | ECR pull (Account repo), CloudWatch log creation, Secrets Manager GetSecretValue (account prefix) |
| `ecs_task_role_account` | ecs-tasks | DynamoDB CRUD on Accounts + Transactions tables, SQS SendMessage to Logging queue, KMS decrypt |
| `ecs_execution_role_client` | ecs-tasks | ECR pull (Client repo), CloudWatch log creation, Secrets Manager GetSecretValue (client prefix) |
| `ecs_task_role_client` | ecs-tasks | SQS SendMessage to Logging, Email, and Reassignment queues, KMS decrypt |
| `lambda_execution_role_logging` | lambda | CloudWatch logs, SQS ReceiveMessage/DeleteMessage on Logging queue, DynamoDB PutItem on Logs table |
| `lambda_execution_role_user` | lambda | CloudWatch logs, Cognito Admin CRUD, DynamoDB CRUD on Users table, SQS SendMessage to Reassignment queue |
| `lambda_execution_role_sftp_fetch` | lambda | CloudWatch logs, Secrets Manager (sftp prefix), S3 operations on `transactions/*`, EventBridge PutEvents |
| `lambda_execution_role_s3_ingest` | lambda | CloudWatch logs, S3 GetObject/PutObject on SFTP bucket, DynamoDB PutItem on Transactions table, EventBridge PutEvents |
| `lambda_execution_role_anomaly_detection` | lambda | CloudWatch logs, DynamoDB Query on Transactions, SQS SendMessage to Fraud queue |
| `lambda_execution_role_fraud_ai_explainer` | lambda | CloudWatch logs, SQS ReceiveMessage on Fraud queue, DynamoDB GetItem (Transactions + Users), Bedrock InvokeModel, SQS SendMessage to Email queue |
| `lambda_execution_role_email` | lambda | CloudWatch logs, SQS ReceiveMessage on Email queue, SES SendEmail |
| `lambda_execution_role_transaction_query` | lambda | CloudWatch logs, DynamoDB Query on Transactions (ClientTimeIndex GSI) |
| `lambda_execution_role_audit_query` | lambda | CloudWatch logs, DynamoDB Query on Logs table (ClientIndex, AgentIndex, AllIndex GSIs) |
| `lambda_execution_role_outbox_poller` | lambda | CloudWatch logs, DynamoDB Query/Update on Transaction Outbox table, SQS SendMessage to Logging queue |

#### Design Notes

- **CloudFront-only ALB ingress:** ALB accepts traffic exclusively from the CloudFront managed prefix list (`com.amazonaws.global.cloudfront.origin-facing`). Prevents WAF bypass via direct ALB DNS access.
- **Per-AZ ECS security groups:** Four separate ECS SGs enable AZ-granular policy without cross-AZ traffic leakage.
- **No egress on stateful services:** RDS, ElastiCache, and VPC endpoint SGs have no egress rules — return traffic handled by stateful connection tracking.
- **Execution vs task roles:** ECS *execution* roles are assumed by the ECS agent (before container starts) for ECR pulls, Secrets Manager injection, and log group creation. ECS *task* roles are assumed by the running container for application-level permissions.
- **IAM name-reconstruction pattern:** Security module is position 3; data-layer is position 4. IAM policies reconstruct DynamoDB table names and SQS queue names using locals that mirror downstream module naming conventions to avoid circular references.

---

### data-layer

**Path:** `modules/data-layer/`

Provisions all persistent data stores: Aurora PostgreSQL 15 for relational client data, five DynamoDB tables for operational and transactional data, two ElastiCache Redis clusters for caching, and Secrets Manager secrets for all generated credentials.

#### Resources

**Aurora (RDS):**

| Resource | Purpose |
|---|---|
| `aws_rds_cluster.primary` | Aurora PG15 cluster (writer + async reader, Multi-AZ) |
| `aws_rds_cluster_instance.writer` | Writer instance in AZ-1a (promotion tier 0) |
| `aws_rds_cluster_instance.reader` | Reader instance in AZ-1b (promotion tier 1) |
| `aws_db_subnet_group.main` | Private DB subnet group across 2 AZs |
| `aws_rds_cluster_parameter_group.main` | Custom PG15 params — enforces `rds.force_ssl=1` |
| `aws_iam_role.rds_monitoring` | Enhanced monitoring role for OS-level metrics |

**DynamoDB Tables (5):**

| Table | Hash Key | Range Key | Notable GSIs | Streams | TTL | Consumer(s) |
|---|---|---|---|---|---|---|
| `accounts` | `accountID` | — | clientID, accountType, accountStatus, branchID, agentID (5 GSIs) | `NEW_AND_OLD_IMAGES` | — | Account ECS |
| `logs` | `log_id` | `datetime` | ClientIndex, AgentIndex, AllIndex | Disabled | `expires_at` | logging Lambda, audit_query Lambda |
| `users` | `userId` | — | EmailIndex | Disabled | — | user Lambda, Client ECS |
| `transactions` | `transaction_id` | `timestamp` | ClientTimeIndex (client_id + timestamp) | `NEW_AND_OLD_IMAGES` | — | Account/Client ECS, s3_ingest, anomaly_detection, fraud_ai_explainer, transaction_query |
| `transaction_outbox` | `outbox_id` | `created_at` | StatusCreatedAtIndex | Disabled | — | outbox_poller Lambda |

All tables: `PAY_PER_REQUEST` billing, PITR enabled, KMS encryption, deletion protection configurable.

**ElastiCache Redis (2):**

| Cluster | Service | Node Type (default) | Auth | Failover |
|---|---|---|---|---|
| `account` | Account Service cache | `cache.t3.micro` | 64-char AUTH token (Secrets Manager) | None (single-node) |
| `client` | Client Service cache | `cache.t3.micro` | 64-char AUTH token (Secrets Manager) | None (single-node) |

Both clusters: transit encryption enabled, at-rest encryption with `kms_elasticache`, Redis eviction policy `allkeys-lru`.

#### Inputs

| Name | Type | Required | Default | Description |
|---|---|---|---|---|
| `project_name` | `string` | Yes | — | Resource naming prefix |
| `environment` | `string` | Yes | — | `dev` or `prod` |
| `availability_zones` | `list(string)` | Yes | — | 2 AZs (index 0 = AZ-1a) |
| `private_db_subnet_1_id` / `private_db_subnet_2_id` | `string` | Yes | — | Private DB subnet IDs |
| `sg_rds_primary_id` | `string` | Yes | — | Security group ID for Aurora |
| `sg_elasticache_account_id` / `sg_elasticache_client_id` | `string` | Yes | — | Security group IDs for Redis |
| `kms_rds_arn` / `kms_dynamodb_arn` / `kms_elasticache_arn` / `kms_secrets_manager_arn` | `string` | Yes | — | KMS key ARNs |
| `create_rds_cluster` | `bool` | No | `true` | Set `false` on free-tier AWS accounts |
| `rds_instance_class` | `string` | Yes | — | `db.t3.medium` (dev), `db.r6g.large` (prod) |
| `rds_backup_retention_days` | `number` | Yes | — | Min 7 dev, 30 prod |
| `dynamodb_deletion_protection` | `bool` | Yes | — | Enable deletion protection on all tables |

#### Outputs

| Name | Description | Consumed By |
|---|---|---|
| `rds_cluster_endpoint` | Aurora writer endpoint | compute (Client Service `DB_URL`) |
| `rds_cluster_port` | Aurora port (5432) | compute |
| `rds_cluster_identifier` | Cluster identifier | monitoring, backup |
| `dynamodb_table_accounts_name` / `arn` | Accounts table | serverless, backup |
| `dynamodb_table_logs_name` | Logs table | serverless |
| `dynamodb_table_users_name` | Users table | serverless |
| `dynamodb_table_transactions_name` / `arn` / `stream_arn` | Transactions table | serverless, compute, backup |
| `dynamodb_table_transaction_outbox_name` / `arn` | Transaction Outbox table | serverless, backup |
| `elasticache_account_primary_endpoint_address` / `port` | Account Redis | compute |
| `elasticache_client_primary_endpoint_address` / `port` | Client Redis | compute |
| `secret_rds_master_password_arn` | RDS password ARN | compute (ECS secrets injection) |
| `secret_redis_account_auth_arn` / `secret_redis_client_auth_arn` | Redis AUTH ARNs | compute |

#### Design Notes

- **5 DynamoDB tables:** The `transaction_outbox` table supports the transactional outbox pattern — the Client ECS service writes email outbox records atomically to Aurora, and the `outbox_poller` Lambda polls this table to publish messages to SQS asynchronously.
- **TLS enforced at DB level:** `rds.force_ssl=1` in the cluster parameter group rejects connections without TLS.
- **ElastiCache single-node by design:** No automatic failover. Services handle cache misses gracefully by falling back to DynamoDB/RDS.
- **TTL dual-field pattern on Logs table:** `datetime` (ISO 8601 string) is the human-readable range key. `expires_at` (Unix epoch integer) is the DynamoDB TTL attribute. The Logging Lambda **must** write both. Providing `expires_at` as an ISO string silently fails TTL — items never expire.

---

### storage

**Path:** `modules/storage/`

Creates S3 buckets with distinct retention and access patterns. All buckets block public access.

#### Resources

| Bucket | Logical Name | Encryption | Versioning | Lifecycle | Notes |
|---|---|---|---|---|---|
| SFTP transactions | `sftp` | SSE-KMS | Enabled | Abort incomplete multipart (7d); expire `transactions/` (90d) | SFTP Fetch Lambda writes here |
| KYC documents | `documents` | SSE-KMS | Enabled | None (indefinite retention) | Verification Lambda uploads here |
| Frontend SPA | `frontend` | SSE-KMS | Enabled | None | Private; served via CloudFront OAC only |
| ALB access logs | `alb_logs` | SSE-AES256 | None | Expire logs (90d) | ALB limitation: no KMS support |

#### Outputs

| Name | Description | Consumed By |
|---|---|---|
| `s3_sftp_bucket_name` | SFTP bucket name | serverless |
| `s3_documents_bucket_name` | Documents bucket name | serverless |
| `s3_frontend_bucket_id` | Frontend bucket ID | cdn (OAC association) |
| `s3_frontend_bucket_arn` | Frontend bucket ARN | cdn (bucket policy) |
| `s3_frontend_bucket_domain_name` | Frontend bucket **regional** domain name | cdn (CloudFront origin — must use regional form for OAC) |
| `alb_logs_bucket_name` | ALB logs bucket name | compute |

---

### serverless

**Path:** `modules/serverless/`

Implements the entire event-driven backend. Orchestrates 11 Lambda functions, 9 SQS queues (5 queues + 4 DLQs), 4 EventBridge rules, and DynamoDB stream event source mappings. All Lambda functions run outside the VPC and reach AWS services via public endpoints.

#### Lambda Functions (11)

| # | Function | Runtime | Memory | Timeout | Trigger |
|---|---|---|---|---|---|
| 1 | `logging` | Python 3.12 | 128 MB | 5 s | SQS Logging queue |
| 2 | `user` | Python 3.12 (ECR image) | 128 MB | 10 s | ALB `/api/v1/users/*` |
| 3 | `sftp_fetch` | Java 17 (fat JAR via S3) | 1024 MB | 300 s | EventBridge `sftp_schedule` (rate 5 min dev / 1 hr prod) |
| 4 | `s3_ingest` | Java 17 (fat JAR via S3) | 1024 MB | 300 s | EventBridge `s3_ingest_schedule` (rate 5 min) |
| 5 | `anomaly_detection` | Java 17 (fat JAR via S3) | 512 MB | 60 s | EventBridge rule (`transaction-for-review` event) |
| 6 | `fraud_ai_explainer` | Python 3.12 | 256 MB | 30 s | SQS Fraud Notification queue (batch_size=1) |
| 7 | `email` | Python 3.12 (ECR image) | 128 MB | 10 s | SQS Email Notifications queue |
| 8 | `transaction_query` | Java 17 (fat JAR via S3) | 512 MB | 30 s | ALB `/api/v1/transactions/*`, `/api/v1/fraud/*` |
| 9 | `audit_query` | Python 3.12 | 256 MB | 10 s | ALB `/api/v1/logs/*`, `/api/v1/clients/*/activity` |
| 10 | `outbox_poller` | Java 17 (fat JAR via S3) | 512 MB | 60 s | EventBridge `outbox_poller_schedule` (rate 1 min) |

#### SQS Queues (5 queues + 4 DLQs)

| Queue | Producer(s) | Consumer | DLQ | Retention |
|---|---|---|---|---|
| `logging` | Account ECS, Client ECS, outbox_poller Lambda | logging Lambda | `logging_dlq` (3 retries) | 4 days |
| `fraud_notification` | anomaly_detection Lambda | fraud_ai_explainer Lambda | `fraud_notification_dlq` (3 retries) | 14 days |
| `fraud_permanent_errors` | fraud_ai_explainer Lambda (unrecoverable failures) | Ops manual review | None | 14 days |
| `email_notifications` | fraud_ai_explainer Lambda, Client ECS | email Lambda | `email_notifications_dlq` (5 retries) | 4 days |
| `reassignment` | user Lambda, Client ECS | Client ECS | `reassignment_dlq` (5 retries) | 4 days |

#### EventBridge Rules (4)

| Rule | Schedule / Pattern | Target |
|---|---|---|
| `sftp_schedule` | `rate(5 minutes)` dev / `rate(1 hour)` prod | sftp_fetch Lambda |
| `s3_ingest_schedule` | `rate(5 minutes)` | s3_ingest Lambda |
| `transaction_review` | Event: `source=crm.sftp-fetch`, `detail-type=transaction-for-review` | anomaly_detection Lambda |
| `outbox_poller_schedule` | `rate(1 minute)` | outbox_poller Lambda |

#### DynamoDB Stream Event Source Mappings

| Stream | Consumer |
|---|---|
| `transactions` stream | logging Lambda |
| *(Fraud queue → fraud_ai_explainer via SQS, not DynamoDB stream)* | — |

#### Design Notes

- **Transaction ingestion pipeline (steps 14–19):** EventBridge triggers `sftp_fetch` every 5 min → extracts CSVs from SFTP EC2 → uploads to S3 SFTP bucket → EventBridge triggers `s3_ingest` → writes to Transactions DynamoDB → publishes `transaction-for-review` event → `anomaly_detection` runs Z-score/velocity/geo-shift checks → flags anomalies to `fraud_notification` SQS → `fraud_ai_explainer` invokes Amazon Bedrock (Claude Haiku 4.5) for AI explanation → publishes to `email_notifications` SQS → `email` Lambda sends fraud alert via SES.
- **Transactional outbox pattern:** Client ECS writes an email outbox record atomically to Aurora RDS. The `outbox_poller` Lambda (rate 1 min) polls the `transaction_outbox` DynamoDB table and publishes pending messages to the SQS Logging queue, ensuring at-least-once delivery without distributed transactions.
- **fraud_permanent_errors queue:** When `fraud_ai_explainer` encounters an unrecoverable failure (e.g. Bedrock unavailable after retries), it routes the message to this queue rather than blocking the DLQ with retries. Ops can replay manually.
- **Shared Java fat JAR:** `sftp_fetch`, `s3_ingest`, `anomaly_detection`, `transaction_query`, and `outbox_poller` share the same compiled fat JAR uploaded to S3. Each function specifies a different handler class. The JAR is deployed via `aws_s3_object` before the Lambda functions are updated.
- **VPC-free Lambdas:** All 11 functions run outside the VPC. VPC placement is not required and would add cold-start latency.
- **Email Lambda batch_size=1:** Ensures a single failed SES send does not block alert delivery for other recipients.

---

### sftp-ec2

**Path:** `modules/sftp-ec2/`

Provisions an EC2-based SFTP server acting as the mock core banking mainframe. The SFTP Fetch Lambda connects to this server on port 2222 to retrieve batched transaction CSV files. This module is optional — controlled by `var.enable_sftp_ec2` (count-gated).

#### Resources

| Resource Type | Logical Name | Purpose |
|---|---|---|
| `data.aws_ami.al2023` | — | Latest Amazon Linux 2023 AMI (dynamic lookup) |
| `aws_security_group` | `sftp_server` | SSH on port 22 from admin CIDR; SFTP port (2222) open to `0.0.0.0/0` |
| `aws_instance` | `sftp` | AL2023 EC2 instance; SFTP daemon on port 2222 via `user_data`; IMDSv2 required |
| `aws_eip` | `sftp` | Static Elastic IP — SFTP Fetch Lambda connects to this address |
| `aws_eip_association` | `sftp` | Associates EIP with EC2 instance |

The `user_data` script installs `policycoreutils-python-utils`, adds port 2222 as a permitted SSH port via SELinux `semanage`, and restarts SSHD. Post-provisioning SFTP chroot configuration (user setup, `/upload` directory, password auth) is done manually.

#### Inputs

| Name | Type | Required | Default | Description |
|---|---|---|---|---|
| `project_name` | `string` | Yes | — | Resource naming prefix |
| `environment` | `string` | Yes | — | `dev` or `prod` |
| `vpc_id` | `string` | Yes | — | VPC ID (for SG association) |
| `subnet_id` | `string` | Yes | — | Public subnet ID for the EC2 instance |
| `key_name` | `string` | Yes | — | EC2 key pair name for SSH admin access |
| `instance_type` | `string` | No | `t3.micro` | EC2 instance type |
| `sftp_port` | `number` | No | `2222` | SFTP listening port (matches `SftpIngestHandler` default) |
| `ssh_admin_cidr` | `string` | Yes | — | Admin CIDR for SSH port 22 ingress |
| `instance_name` | `string` | No | — | Name tag for the EC2 instance |

#### Outputs

| Name | Description |
|---|---|
| `sftp_ec2_instance_id` | EC2 instance ID |
| `sftp_ec2_public_ip` | Elastic IP address — used as `SFTP_HOST` in sftp_fetch Lambda env vars |
| `sftp_ec2_public_dns` | EC2 public DNS name |

#### Design Notes

- **Port 2222:** The SFTP daemon is configured on a non-standard port to avoid conflict with the standard SSH admin port (22). The Lambda's `SFTP_PORT` environment variable must match.
- **`lifecycle { ignore_changes = [ami] }`:** Prevents Terraform from replacing the instance when a new Amazon Linux 2023 AMI is released. The instance is only replaced on explicit re-provisioning.
- **Manual post-provisioning:** SFTP user creation, chroot directory layout (`/upload`, `/upload/processed`), and password configuration are performed manually after first apply. These are not managed by Terraform.
- **SFTP credentials in Secrets Manager:** The Lambda uses `{project}/{env}/sftp/credentials` in Secrets Manager for SFTP username and password — not injected via task definition.
- **`enable_sftp_ec2 = false` for prod:** In a real production environment, the SFTP server would be replaced by the actual core banking mainframe. Set `enable_sftp_ec2 = false` to skip this module.

---

### sftp-pipeline

**Path:** `modules/sftp-pipeline/`

Implements an alternative external SFTP ingestion endpoint using AWS Transfer Family (managed SFTP). Core banking systems upload CSV files to a managed SFTP server; Transfer Family writes directly to S3. **This module is not currently instantiated in `main.tf`** — the `sftp-ec2` module provides the active SFTP server. This module is retained for reference and potential future migration to managed Transfer Family.

#### Resources

| Resource Type | Logical Name | Purpose |
|---|---|---|
| `aws_transfer_server` | `sftp` | Managed SFTP server (PUBLIC endpoint, SERVICE_MANAGED identity) |
| `aws_transfer_user` | `bank_upload` | SFTP user with logical home directory mapped to `/<bucket>/transactions/incoming` |
| `aws_transfer_ssh_key` | `bank_upload` | SSH public key for the SFTP user |
| `aws_iam_role` | `transfer_logging` | Allows Transfer Family to write CloudWatch logs |
| `aws_iam_role` | `transfer_s3_access` | Allows Transfer Family to write files to S3 (scoped to `transactions/*` prefix) |

---

### compute

**Path:** `modules/compute/`

Provisions the containerised application tier: three ECR repositories, a shared ECS Fargate cluster, four ECS services (Account and Client across two AZs), one on-demand k6 load test task, an internet-facing ALB with path-based routing to ECS tasks and Lambda functions, and CPU-targeted auto-scaling on all four services.

#### Resources

**ECR Repositories (3):**

| Repository | Logical Name | Tags | Scan |
|---|---|---|---|
| Account Service | `account_service` | Immutable | Scan on push |
| Client Service | `client_service` | Immutable | Scan on push |
| k6 Load Test | `k6` | Immutable | Scan on push |

**ECS:**

| Resource | Logical Name | Purpose |
|---|---|---|
| `aws_ecs_cluster` | `main` | Shared cluster with Container Insights enabled |
| `aws_ecs_task_definition` | `account` | Account Service — DynamoDB + Redis; no RDS |
| `aws_ecs_task_definition` | `client` | Client Service — Aurora RDS + Redis; no DynamoDB |
| `aws_ecs_task_definition` | `k6` | k6 load test task (on-demand; no ECS service) |
| `aws_ecs_service` | `account_primary` | Account Service in AZ-1a |
| `aws_ecs_service` | `account_secondary` | Account Service in AZ-1b |
| `aws_ecs_service` | `client_primary` | Client Service in AZ-1a |
| `aws_ecs_service` | `client_secondary` | Client Service in AZ-1b |

**Client Service environment variables (injected at task start):**

| Variable | Source | Purpose |
|---|---|---|
| `DB_URL` | Terraform (constructed from RDS endpoint) | Full JDBC URL — `jdbc:postgresql://{endpoint}:5432/crmdb` |
| `DB_USERNAME` | Terraform | Aurora master username |
| `DB_PASSWORD` | Secrets Manager | Aurora master password (injected via ECS secrets block) |
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_SSL` | Terraform | ElastiCache Client endpoint |
| `REDIS_PASSWORD` | Secrets Manager | Redis AUTH token |
| `COGNITO_ISSUER_URI` / `COGNITO_JWKS_URI` | Terraform | JWT validation endpoints |
| `CORS_ALLOWED_ORIGINS` | Variable | Allowed CORS origins |
| `LOG_SQS_QUEUE_URL` | Terraform | Logging SQS queue |
| `EMAIL_SQS_QUEUE_URL` | Terraform | Email notifications SQS queue |
| `REASSIGNMENT_SQS_QUEUE_URL` | Terraform | Client-agent reassignment SQS queue |
| `ACCOUNT_SERVICE_URL` | Terraform (ALB DNS) | Inter-service URL for GDPR cascade calls to Account service |
| `TRANSACTION_SERVICE_URL` | Terraform (ALB DNS) | Inter-service URL for GDPR cascade calls to Transaction service |
| `AUDIT_SERVICE_URL` | Terraform (ALB DNS) | Inter-service URL for GDPR cascade calls to Audit service |
| `GDPR_ALERT_EMAIL` | Variable | Email addresses for GDPR alerts |
| `SPRING_PROFILES_ACTIVE` | Terraform | Set to `prod` |

**ALB Routing Rules (path-based, evaluated in priority order):**

| Priority | Path Pattern | Target | Notes |
|---|---|---|---|
| 100 | `/api/v1/accounts`, `/api/v1/accounts/*` | Account Service ECS | |
| 150 | `/api/v1/clients/*/verify` | Verification Lambda | Must evaluate before client wildcard |
| 200 | `/api/v1/clients`, `/api/v1/clients/*` | Client Service ECS | |
| 210 | `/api/v1/admin`, `/api/v1/admin/*` | Client Service ECS | Admin operations |
| 220 | `/api/v1/monitoring`, `/api/v1/monitoring/*` | Client Service ECS | Health/monitoring endpoints |
| 250 | `/api/v1/transactions/*`, `/api/v1/fraud/*` | Transaction Query Lambda | Read-only transaction + fraud queries |
| 260 | `/api/v1/logs`, `/api/v1/logs/*` | Audit Query Lambda | Audit log queries |
| 265 | `/api/v1/clients/*/activity` | Audit Query Lambda | Per-client activity feed |
| 300 | `/api/v1/users`, `/api/v1/users/*` | User Lambda | Admin user management |

**Auto-Scaling (4 services):**

All four ECS services: target-tracking CPU 60%, scale-out cooldown 60s, scale-in cooldown 300s. Min 1 / Max 6 per service (dev), Min 2 / Max 6 (prod).

#### Design Notes

- **No `ignore_changes` on client task definition:** The `aws_ecs_task_definition.client` resource does NOT have `lifecycle { ignore_changes = [container_definitions] }`. Terraform creates a new task definition revision whenever env vars change. Running ECS services are protected from automatic redeployment by `ignore_changes = [task_definition]` on the `aws_ecs_service` resources — CI/CD controls which revision the services actually run.
- **GDPR inter-service URLs via ALB DNS:** `ACCOUNT_SERVICE_URL`, `TRANSACTION_SERVICE_URL`, and `AUDIT_SERVICE_URL` all point to the ALB DNS name (`local.gdpr_service_base_url`). This ensures URLs are always present even when a custom domain is not configured.
- **Service data separation:** Account Service task definitions include DynamoDB and Redis only — no RDS. Client Service includes RDS and Redis only — no direct DynamoDB access. Cross-service calls go through the ALB.
- **Secrets injection via ECS:** Sensitive values (RDS password, Redis AUTH tokens) are injected via the ECS `secrets` block using Secrets Manager ARNs. Containers never receive plaintext credentials as environment variables.
- **k6 on-demand task:** The k6 task definition is provisioned but no ECS service is attached. Start a k6 run manually with `aws ecs run-task`. The task targets the ALB directly via `api-origin.{domain}` inside the VPC.
- **FARGATE_SPOT excluded:** Spot interruptions are incompatible with the zero-downtime SLA. All tasks run on on-demand FARGATE capacity.

---

### cdn

**Path:** `modules/cdn/`

Delivers the React SPA via CloudFront with WAF protection. Manages two origins (private S3 frontend via OAC, ALB API backend), path-based cache behaviours, a CloudFront Function for SPA client-side routing, optional custom domain with Route 53 alias records, and a WAF Web ACL with four managed and custom rules.

#### Resources

| Resource Type | Logical Name | Purpose |
|---|---|---|
| `aws_s3_bucket` | `cloudfront_logs` | CloudFront access log delivery bucket (AES256, 90-day expiration) |
| `aws_cloudfront_function` | `spa_router` | Rewrites dot-free paths to `/index.html`; passes through static assets |
| `aws_cloudfront_origin_access_control` | `frontend` | OAC for private S3 origin (SigV4 signing) |
| `aws_wafv2_web_acl` | `cloudfront` | WAF Web ACL (4 rules; created in us-east-1 via provider alias) |
| `aws_cloudfront_distribution` | `main` | CloudFront distribution — dual origin, path-based behaviours |
| `aws_s3_bucket_policy` | `frontend` | Grants CloudFront OAC `s3:GetObject` on frontend bucket |
| `aws_route53_record` | `apex`, `www`, `api_origin` | Alias records → CloudFront (apex, www) and ALB (api-origin) |

**WAF Rules (in priority order):**

| Priority | Rule | Type | Action |
|---|---|---|---|
| 10 | `AWSManagedRulesCommonRuleSet` | Managed | Block (OWASP Top 10) |
| 20 | `AWSManagedRulesKnownBadInputsRuleSet` | Managed | Block (Log4Shell, SSRF) |
| 30 | `AWSManagedRulesSQLiRuleSet` | Managed | Block |
| 40 | IP Rate Limit | Custom rate-based | Block requests > 2000/5min from single IP |

**CloudFront Cache Behaviours:**

| Path Pattern | Origin | Cache Policy | CF Function |
|---|---|---|---|
| `/api/*` | ALB | CachingDisabled + AllViewerExceptHostHeader | None |
| `*` (default) | S3 (via OAC) | CachingOptimized | `spa_router` (React route rewrites) |

#### Design Notes

- **`spa_router` CloudFront Function:** Rewrites dot-free path requests (React client-side routes) to `/index.html` so the SPA handles routing. Paths containing `.` (static assets) are passed through unchanged.
- **WAF must be in us-east-1:** CloudFront-scoped WAF Web ACLs can only be created in us-east-1. The `aws.us_east_1` provider alias is required.
- **OAC vs OAI:** Uses Origin Access Control (OAC) — the current AWS standard. The bucket policy condition key is `AWS:SourceArn` (capital AWS); lowercase silently fails and causes 403 errors.
- **Host header stripping:** The `/api/*` behaviour uses `AllViewerExceptHostHeader` to strip the `Host` header before forwarding to the ALB, preventing ALB routing rejections.

---

### monitoring

**Path:** `modules/monitoring/`

Terminal observability module. Creates CloudTrail for API-level audit logging, VPC Flow Logs for network-level visibility, an SNS alarm topic, and CloudWatch alarms spanning ECS, ALB, RDS, DynamoDB (5 tables), ElastiCache, SQS, and Lambda. Nothing depends on monitoring outputs.

#### Resources

**CloudTrail:**

| Resource | Purpose |
|---|---|
| `aws_s3_bucket.cloudtrail` | Long-term CloudTrail log storage (AES256, 365-day lifecycle) |
| `aws_cloudwatch_log_group.cloudtrail` | Operational CloudTrail log group (365-day retention, KMS) |
| `aws_cloudtrail.main` | Multi-region trail; log file validation enabled; S3 + CloudWatch delivery |

**VPC Flow Logs:**

| Resource | Purpose |
|---|---|
| `aws_cloudwatch_log_group.vpc_flow_logs` | VPC Flow Log group (365-day retention, KMS) |
| `aws_flow_log.vpc` | Captures ALL traffic (ACCEPT + REJECT) to CloudWatch |

**Alarms (15+):**

| Category | Alarms |
|---|---|
| ECS (2) | Account CPU >80%, Client CPU >80% |
| ALB (3) | 5XX >10/min, UnhealthyHosts ≥1, p99 response time >2s |
| RDS (2) | CPU >80%, Connections >80 |
| DynamoDB (5) | SystemErrors ≥1 per table (one alarm per table via `for_each`) |
| ElastiCache (1) | Account Redis CPU >80% |
| SQS (4) | Fraud queue depth >100, Fraud DLQ ≥1, Fraud Permanent Errors ≥1, Logging DLQ ≥1 |
| Lambda (6) | Errors ≥1: anomaly_detection, fraud_ai_explainer, user, email Lambda; Logging errors ≥5; Anomaly p99 duration >25s |

#### Design Notes

- **Multi-region CloudTrail:** Captures API calls from all regions. Log file validation detects post-delivery tampering.
- **`treat_missing_data = "notBreaching"`:** Prevents false positive alerts during Lambda cold starts or when no messages are flowing through SQS.
- **DynamoDB alarms use `for_each`:** Iterates over `dynamodb_table_names` (5 tables). Keys are static strings derived from input variables — always resolvable during `terraform import`.
- **Lambda duration alarm uses p99:** Catches outlier slow invocations approaching the 30-second timeout. Average duration masks tail latency.

---

### backup

**Path:** `modules/backup/`

Centralised backup module implementing the backup and restore strategy (NFR §2c). Creates an AWS Backup vault, plan, and selection targeting Aurora RDS and all DynamoDB tables. Provides a single pane of glass in the AWS Backup console for all backup jobs, recovery points, and restore history.

#### Resources

| Resource Type | Logical Name | Purpose |
|---|---|---|
| `aws_kms_key` | `backup` | Customer-managed KMS key encrypting all recovery points in the vault |
| `aws_kms_alias` | `backup` | Friendly alias for the backup KMS key |
| `aws_iam_role` | `backup` | Grants AWS Backup service permissions to snapshot RDS and DynamoDB |
| `aws_iam_role_policy_attachment` | `backup`, `backup_restore`, `backup_dynamodb` | Attaches AWS-managed policies for backup and restore operations |
| `aws_backup_vault` | `main` | KMS-encrypted vault storing all recovery points |
| `aws_backup_plan` | `main` | Daily backup at 02:00 UTC; configurable retention (default 30 days) |
| `aws_backup_selection` | `main` | Targets: Aurora RDS cluster ARN + all DynamoDB table ARNs |

#### Inputs

| Name | Type | Required | Default | Description |
|---|---|---|---|---|
| `project_name` | `string` | Yes | — | Resource naming prefix |
| `environment` | `string` | Yes | — | `dev` or `prod` |
| `rds_cluster_arn` | `string` | No | `null` | Aurora cluster ARN (omit when `create_rds_cluster = false`) |
| `dynamodb_table_arns` | `list(string)` | Yes | — | ARNs of all DynamoDB tables to back up |
| `backup_retention_days` | `number` | No | `30` | How many days to retain recovery points |

#### Design Notes

- **RDS optional:** `rds_cluster_arn` accepts `null` (using `compact()` to filter the backup selection). When `create_rds_cluster = false` (free-tier accounts), only DynamoDB tables are backed up.
- **Dedicated KMS key:** The backup vault uses its own KMS key (`alias/…-backup`) separate from the data-layer keys. This allows the backup key rotation and access policy to be managed independently.
- **Daily at 02:00 UTC:** Off-peak for ap-southeast-1 (10:00 SGT). Start window 60 min, completion window 120 min.
- **Terminal module:** No other module depends on backup outputs.

---

## Cross-Module Dependency Graph

```
vpc-networking ──────────────────────────────────────► security
     │                                                      │
     │                                                      │
     ▼                                                      ▼
 sftp-ec2        auth ─────────────────────────► serverless ◄─── data-layer ◄─┐
 (optional)        │                                  │                        │
                   └──────────► security ─────────────┘                       │
                                    │                                          │
                                    ▼                                          │
                                 compute ◄──────────────── storage ────────────┘
                                    │
                                    ▼
                                   cdn
                                    │
                               monitoring
                                    │
                                 backup
```

**Tabular view:**

| Module | Direct Dependencies | Output Consumers |
|---|---|---|
| `vpc-networking` | none | `security`, `data-layer`, `compute`, `monitoring`, `sftp-ec2` |
| `auth` | none | `security`, `serverless`, `compute` |
| `security` | `vpc-networking`, `auth` | `data-layer`, `storage`, `serverless`, `compute`, `monitoring` |
| `data-layer` | `vpc-networking`, `security` | `serverless`, `compute`, `monitoring`, `backup` |
| `storage` | `security` | `serverless`, `compute`, `cdn` |
| `serverless` | `security`, `data-layer`, `storage`, `auth` | `compute`, `monitoring` |
| `sftp-ec2` | `vpc-networking` | *(terminal — SFTP host/IP referenced in Lambda env vars via tfvars)* |
| `sftp-pipeline` | `storage`, `security` | *(terminal — not currently instantiated in main.tf)* |
| `compute` | `vpc-networking`, `security`, `data-layer`, `auth`, `serverless`, `storage` | `cdn`, `monitoring` |
| `cdn` | `storage`, `compute` | *(terminal)* |
| `monitoring` | `vpc-networking`, `security`, `compute`, `data-layer`, `serverless` | *(terminal)* |
| `backup` | `data-layer` | *(terminal)* |

---

## Common Variables

These variables are required by most or all modules. Define them once in `environments/dev/dev.tfvars`:

| Variable | Type | Default | Description |
|---|---|---|---|
| `aws_region` | `string` | `ap-southeast-1` | AWS region for all resources |
| `environment` | `string` | `dev` | Environment name (`dev` or `prod`) |
| `project_name` | `string` | `itsa-testing-setup` | Prefix for all resource names |
| `availability_zones` | `list(string)` | `["ap-southeast-1a", "ap-southeast-1b"]` | Two AZs for multi-AZ resources |
| `vpc_cidr` | `string` | `10.0.0.0/16` (dev), `10.1.0.0/16` (prod) | VPC CIDR block |
| `cost_center` | `string` | `CS301` | Cost allocation tag |
| `created_date` | `string` | `2026-02-21` | Project creation date tag |

---

## Getting Started

### Prerequisites

- Terraform >= 1.10 (required for native S3 locking via `use_lockfile`)
- AWS CLI configured with a named profile (default: `itsa-g1t2`)

### Step 0: Bootstrap Remote State (new AWS account — run once)

`terraform init` will fail if the S3 state bucket does not exist. Run these AWS CLI commands **before** `terraform init`. Replace `<your-bucket-name>` and `<your-profile>` with your own values, then update `provider.tf` `backend "s3"` block with the same bucket name.

```bash
# 1. Create the state bucket
aws s3api create-bucket \
  --bucket <your-bucket-name> \
  --region ap-southeast-1 \
  --create-bucket-configuration LocationConstraint=ap-southeast-1 \
  --profile <your-profile>

# 2. Enable versioning (allows state rollback)
aws s3api put-bucket-versioning \
  --bucket <your-bucket-name> \
  --versioning-configuration Status=Enabled \
  --profile <your-profile>

# 3. Enable server-side encryption
aws s3api put-bucket-encryption \
  --bucket <your-bucket-name> \
  --server-side-encryption-configuration '{"Rules":[{"ApplyServerSideEncryptionByDefault":{"SSEAlgorithm":"AES256"}}]}' \
  --profile <your-profile>

# 4. Block all public access
aws s3api put-public-access-block \
  --bucket <your-bucket-name> \
  --public-access-block-configuration "BlockPublicAcls=true,IgnorePublicAcls=true,BlockPublicPolicy=true,RestrictPublicBuckets=true" \
  --profile <your-profile>
```

> **Note:** This project uses Terraform 1.10+ native S3 locking (`use_lockfile = true`) — no DynamoDB lock table is required.

### Step 1: Create your backend.hcl

Each environment has a `backend.hcl` file that points `terraform init` at the correct S3 state bucket. This file is **not** auto-generated — create it at `environments/dev/backend.hcl` before running `terraform init`:

```hcl
bucket  = "<your-bucket-name>"   # must match the bucket created in Step 0
key     = "dev/terraform.tfstate"
region  = "ap-southeast-1"
profile = "<your-aws-profile>"
```

### Step 2: Create your dev.tfvars

Copy `environments/dev/dev.tfvars` and update all values for your account. See the **Required `dev.tfvars` Keys** section below for the minimum required overrides.

### Workflow

```bash
# 1. Initialize — download providers, configure remote state
terraform init -backend-config="environments/dev/backend.hcl"

# 2. Validate — check syntax and configuration
terraform validate

# 3. Format — normalize all .tf files
terraform fmt -recursive

# 4. Plan — preview changes
terraform plan -out=tfplan -var-file="environments/dev/dev.tfvars"

# 5. Apply — create or update infrastructure
terraform apply tfplan

# 6. Destroy — tear down (use with caution)
terraform destroy -var-file="environments/dev/dev.tfvars"
```

### Required `dev.tfvars` Keys

The following variables have no defaults and **must** be set:

```hcl
# Auth
callback_urls    = ["http://localhost:3000/callback"]
logout_urls      = ["http://localhost:3000"]
ses_sender_email = "no-reply@example.com"

# GDPR
gdpr_alert_email      = "agent@example.com"
cors_allowed_origins  = "http://localhost:3000"

# SFTP EC2 (if enable_sftp_ec2 = true)
sftp_ec2_key_name     = "your-key-pair-name"
sftp_ec2_ssh_admin_cidr = "YOUR_IP/32"

# Optional — omit to use CloudFront default certificate
# domain_name           = "itsag1t2.com"
# route53_zone_name     = "itsag1t2.com"
# alarm_email           = "ops@example.com"
```

### Post-Apply Manual Steps

1. **SES email verification:** Check the inbox of `ses_sender_email` and click the AWS verification link. Lambda functions cannot send email until this is complete.
2. **SFTP EC2 configuration:** After first apply, SSH into the SFTP EC2 instance and configure the SFTP user, chroot directory (`/upload`, `/upload/processed`), and password. Update `{project}/{env}/sftp/credentials` in Secrets Manager.
3. **SNS alarm subscription:** Confirm the subscription email sent by AWS SNS to `alarm_email` after first apply.
4. **Lambda fat JAR deployment:** Build with `mvn clean package` and set `lambda_sftp_fetch_jar_path` in `dev.tfvars` before applying serverless resources. The Lambda falls back to a placeholder `index.py` until the JAR is present.
