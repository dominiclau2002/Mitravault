# Terraform Infrastructure — Scrooge Global Bank CRM

**Region:** `ap-southeast-1` (Singapore)
**Provider:** AWS (hashicorp/aws ~> 5.40)
**State Backend:** S3 + DynamoDB lock table

This directory contains the complete Infrastructure as Code for the Scrooge Global Bank CRM system — a cloud-native, zero-trust, event-driven platform built on AWS. The root module orchestrates ten child modules that provision networking, identity, security, data, compute, serverless, CDN, and observability layers.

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
   - [sftp-pipeline](#sftp-pipeline)
   - [compute](#compute)
   - [cdn](#cdn)
   - [monitoring](#monitoring)
5. [Cross-Module Dependency Graph](#cross-module-dependency-graph)
6. [Common Variables](#common-variables)
7. [Getting Started](#getting-started)

---

## Architecture Overview

```
Internet
   │
   ▼
Route 53 ──► CloudFront (WAF) ──────────► S3 (Frontend SPA)
                   │
                   │ /api/*
                   ▼
            ALB (public subnets)
            [CloudFront-prefix-list ingress only]
                   │
         ┌─────────┴─────────┐
         ▼                   ▼
  ECS Account Svc     ECS Client Svc
  (private-app-1/2)   (private-app-1/2)
    DynamoDB + Redis     RDS + Redis
         │                   │
         └─────────┬─────────┘
                   │ SQS (logging)
                   ▼
           Logging Lambda ──► Logs DynamoDB

EventBridge (schedule)
   │
   ▼
SFTP Fetch Lambda ──► EventBridge (transaction-for-review)
                              │
                              ▼
                    Anomaly Detection Lambda
                    ├──► Transactions DynamoDB (write result)
                    └──► SQS Fraud Notification ──► Notification Lambda ──► SES (agent alert)

Cognito (public endpoint) — JWT issued to browser on login; validated by every ECS request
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
| 1 | `vpc-networking` | No dependencies — foundation |
| 2 | `auth` | No dependencies — Cognito and SES are public AWS APIs |
| 3 | `security` | Requires VPC IDs (vpc-networking) and Cognito/SES ARNs (auth) |
| 4 | `data-layer` | Requires subnet IDs, SG IDs, and KMS ARNs (security) |
| 5 | `storage` | Requires KMS S3 ARN (security) |
| 6 | `serverless` | Requires KMS, SG, DynamoDB, S3, Cognito from upstream modules |
| 7 | `sftp-pipeline` | Requires S3 SFTP bucket (storage) and KMS keys (security) |
| 8 | `compute` | Requires everything upstream + SQS URL (serverless) |
| 9 | `cdn` | Requires S3 frontend (storage) + ALB DNS (compute) |
| 10 | `monitoring` | Terminal consumer — depends on all compute outputs for alarm dimensions |

---

## Module Index

| Module | Path | Key AWS Services | Purpose |
|---|---|---|---|
| `vpc-networking` | `modules/vpc-networking` | VPC, Subnets, NAT GW, VPC Endpoints | Network foundation and private egress |
| `auth` | `modules/auth` | Cognito, SES | Identity, RBAC, and transactional email |
| `security` | `modules/security` | KMS, IAM, Security Groups | Zero-trust perimeter — SGs, keys, roles |
| `data-layer` | `modules/data-layer` | Aurora PG, DynamoDB, ElastiCache, Secrets Manager | All persistent data stores |
| `storage` | `modules/storage` | S3 | Multi-tier object storage |
| `serverless` | `modules/serverless` | Lambda, SQS, EventBridge | Event-driven processing pipeline |
| `sftp-pipeline` | `modules/sftp-pipeline` | Transfer Family | External SFTP ingest for batch transactions |
| `compute` | `modules/compute` | ECS Fargate, ALB, ECR, Auto Scaling | Containerized application tier |
| `cdn` | `modules/cdn` | CloudFront, WAF, Route 53 | Global content delivery and WAF protection |
| `monitoring` | `modules/monitoring` | CloudTrail, CloudWatch, VPC Flow Logs, SNS | Observability and audit logging |

---

## Root Module

**Files:** `main.tf`, `variables.tf`, `outputs.tf`, `locals.tf`, `provider.tf`

The root module acts as the orchestration layer. Beyond invoking child modules, it owns two resources that cannot live in child modules due to provider or circular-dependency constraints:

### ACM Certificates

| Certificate | Provider | Purpose |
|---|---|---|
| `aws_acm_certificate.cloudfront` | `aws.us_east_1` | CloudFront HTTPS — must be in us-east-1 (CloudFront requirement) |
| `aws_acm_certificate.alb` | `aws` (ap-southeast-1) | ALB HTTPS listener — same region as ALB |

Both certificates use DNS validation. Validation CNAME records are written to Route 53 via `aws_route53_record.acm_validation`. `aws_acm_certificate_validation` resources block until DNS propagation confirms issuance before the ARNs are passed to the `cdn` and `compute` modules.

Both certificates are created only when `var.domain_name != ""`. Omitting `domain_name` (the default) skips all ACM and Route 53 resources and operates CloudFront on its default `*.cloudfront.net` certificate.

### Route 53

`data.aws_route53_zone.main` looks up the hosted zone by `route53_zone_name` (or falls back to `domain_name`). The zone ID is passed to the `cdn` module for alias record creation.

### Providers

Two AWS provider aliases are configured in `provider.tf`:
- `aws` — default, ap-southeast-1
- `aws.us_east_1` — alias, us-east-1 (required for CloudFront ACM cert and WAF Web ACL)

---

## Modules

---

### vpc-networking

**Path:** `modules/vpc-networking/`

Establishes the multi-AZ network foundation. Creates one VPC spanning two availability zones with three subnet tiers (public, private-app, private-db), dual NAT Gateways for AZ-local egress, and four VPC endpoints for private connectivity to AWS services. Intentionally omits VPC endpoints for DynamoDB, SQS, and CloudWatch — these services route via NAT Gateway by architectural decision.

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

#### Inputs

| Name | Type | Required | Description |
|---|---|---|---|
| `aws_region` | `string` | Yes | AWS region (e.g. `ap-southeast-1`) |
| `project_name` | `string` | Yes | Resource naming prefix |
| `environment` | `string` | Yes | `dev` or `prod` |
| `vpc_cidr` | `string` | Yes | VPC CIDR block (e.g. `10.0.0.0/16`) |
| `availability_zones` | `list(string)` | Yes | Exactly 2 AZs (e.g. `["ap-southeast-1a", "ap-southeast-1b"]`) |
| `public_subnet_cidrs` | `list(string)` | Yes | 2 public subnet CIDRs |
| `private_app_subnet_cidrs` | `list(string)` | Yes | 2 private app subnet CIDRs |
| `private_db_subnet_cidrs` | `list(string)` | Yes | 2 private DB subnet CIDRs |

#### Outputs

| Name | Description | Consumed By |
|---|---|---|
| `vpc_id` | VPC ID | security, compute, monitoring |
| `vpc_cidr` | VPC CIDR block | security |
| `public_subnet_1_id` / `public_subnet_2_id` | Public subnet IDs (AZ-1a/1b) | compute (ALB) |
| `private_app_subnet_1_id` / `private_app_subnet_2_id` | Private app subnet IDs | compute (ECS) |
| `private_db_subnet_1_id` / `private_db_subnet_2_id` | Private DB subnet IDs | data-layer |
| `private_route_table_1_id` / `private_route_table_2_id` | Private route table IDs | — |
| `secretsmanager_endpoint_id` | Secrets Manager VPC endpoint ID | security (SG association) |
| `ecr_dkr_endpoint_id` | ECR DKR VPC endpoint ID | security (SG association) |
| `ecr_api_endpoint_id` | ECR API VPC endpoint ID | security (SG association) |
| `s3_endpoint_id` | S3 gateway endpoint ID | — |

#### Design Notes

- **Circular dependency avoidance:** Interface VPC endpoints (`secretsmanager`, `ecr_dkr`, `ecr_api`) are created here *without* security group IDs. The **security** module attaches SGs via separate `aws_vpc_endpoint_security_group_association` resources. This prevents a circular reference between vpc-networking and security.
- **Dual NAT Gateways:** One NAT per AZ ensures private subnet traffic from AZ-1b does not cross AZ boundaries (cost and latency). Each private route table routes via its local NAT.
- **Deliberate omissions:** DynamoDB, SQS, CloudWatch Logs, and EventBridge do *not* have VPC endpoints. These services route via NAT Gateway. Do not add endpoints for these services without re-evaluating route table and security group configurations.
- **S3 gateway endpoint:** Gateway endpoints are free and injected directly into route tables. No ENI; no security group required.

---

### auth

**Path:** `modules/auth/`

Manages the OAuth 2.0 identity layer with AWS Cognito and SES. Creates a Cognito User Pool with mandatory TOTP MFA, email-based sign-in, two RBAC groups (Admin/Agent), and a verified SES email identity for transactional email. This module has no dependencies on other modules — its outputs feed *into* the security module via the root orchestrator.

#### Resources

| Resource Type | Logical Name | Purpose |
|---|---|---|
| `aws_cognito_user_pool` | `main` | Identity store — TOTP MFA, SRP password policy, email sign-in |
| `aws_cognito_user_pool_domain` | `main` | Hosted UI domain for OAuth 2.0 Authorization Code flow |
| `aws_cognito_user_pool_client` | `main` | Public SPA app client — PKCE, no client secret |
| `aws_cognito_user_group` | `admin` | Admin RBAC group (full system access) |
| `aws_cognito_user_group` | `agent` | Agent RBAC group (client and transaction management) |
| `aws_ses_email_identity` | `sender` | Verified sender identity for Verification and Notification Lambdas |

#### Inputs

| Name | Type | Required | Default | Description |
|---|---|---|---|---|
| `aws_region` | `string` | Yes | — | AWS region for ARN construction |
| `project_name` | `string` | Yes | — | Resource naming prefix |
| `environment` | `string` | Yes | — | `dev` or `prod` |
| `cognito_domain_prefix` | `string` | No | `null` (uses `project_name-environment`) | Hosted UI domain prefix — must be globally unique across all AWS accounts |
| `callback_urls` | `list(string)` | Yes | — | OAuth 2.0 callback URLs (e.g. `http://localhost:3000/callback` for dev) |
| `logout_urls` | `list(string)` | Yes | — | OAuth 2.0 logout redirect URLs |
| `ses_sender_email` | `string` | Yes | — | Email address to verify as SES sender identity |

#### Outputs

| Name | Description | Consumed By |
|---|---|---|
| `cognito_user_pool_id` | User pool ID | serverless (Lambda env vars), compute (ECS env vars) |
| `cognito_user_pool_arn` | Full user pool ARN | security (IAM policy scoping — replaces wildcard `userpool/*`) |
| `cognito_user_pool_endpoint` | Base URL for JWKS discovery (`.well-known/jwks.json`) | — |
| `cognito_client_id` | App client ID | cdn (frontend config) |
| `cognito_domain` | Full hosted UI domain URL | — |
| `ses_identity_arn` | Constructed SES sender ARN | security (IAM policy for Lambda Verification and Notification) |

#### Design Notes

- **MFA enforcement:** `mfa_configuration = "ON"` with TOTP only. SMS MFA is not configured — no SNS SMS spend.
- **PKCE Authorization Code flow:** `generate_secret = false` for the SPA client. Only `ALLOW_REFRESH_TOKEN_AUTH` is enabled on the client (explicit auth flows). Admin operations (User Lambda) use `AdminInitiateAuth` via backend, not the SPA client.
- **Token lifetimes:** Access/ID tokens: 1 hour. Refresh tokens: 30 days. Consistent with session management requirements.
- **User enumeration prevention:** `prevent_user_existence_errors = "ENABLED"` — returns the same error for invalid user or wrong password.
- **SES ARN construction:** `aws_ses_email_identity` does not expose a `.arn` attribute in AWS provider v5.x. The module constructs the ARN locally using `data.aws_caller_identity.current.account_id`.
- **Manual step after first apply:** The SES email identity requires a one-time manual verification. Check the inbox of `ses_sender_email` and click the verification link. Lambda functions cannot send email until this is complete.
- **RBAC via JWT claims:** Cognito groups appear as the `cognito:groups` claim in access tokens. ECS services validate this claim on every request to enforce Admin vs Agent access control.

---

### security

**Path:** `modules/security/`

The zero-trust perimeter module. Creates all security groups that define the network policy, six customer-managed KMS keys for encryption at rest, and fourteen IAM roles (execution and task roles for ECS services plus execution roles for all six Lambda functions). This module is the largest in the codebase and is consumed by every downstream module.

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
| `kms_dynamodb` | `alias/…-kms-dynamodb` | `dynamodb.amazonaws.com` | All 4 DynamoDB tables |
| `kms_elasticache` | `alias/…-kms-elasticache` | `elasticache.amazonaws.com` | Both Redis clusters |
| `kms_s3` | `alias/…-kms-s3` | `cloudtrail.amazonaws.com` | SFTP bucket, Documents bucket, CloudTrail logs |
| `kms_secrets_manager` | `alias/…-kms-secrets-manager` | `secretsmanager.amazonaws.com` | All Secrets Manager secrets |
| `kms_cloudwatch` | `alias/…-kms-cloudwatch` | `logs.ap-southeast-1.amazonaws.com`, `sns.amazonaws.com` | CloudWatch Log Groups + SNS topic |

All keys: 30-day deletion window, annual key rotation enabled, root account retains full `kms:*`.

**IAM Roles (14):**

| Role | Trust | Key Permissions |
|---|---|---|
| `ecs_execution_role_account` | ecs-tasks | ECR pull (Account repo), CloudWatch log creation, Secrets Manager GetSecretValue (account secrets prefix) |
| `ecs_task_role_account` | ecs-tasks | DynamoDB CRUD on Accounts + Transactions tables, SQS SendMessage to Logging queue, KMS decrypt |
| `ecs_execution_role_client` | ecs-tasks | ECR pull (Client repo), CloudWatch log creation, Secrets Manager GetSecretValue (client secrets prefix) |
| `ecs_task_role_client` | ecs-tasks | SQS SendMessage to Logging queue, DynamoDB Query on Logs table (ClientIndex GSI), KMS decrypt |
| `lambda_execution_role_verification` | lambda | CloudWatch logs, SES SendEmail, S3 PutObject/GetObject on Documents bucket, Cognito AdminUpdateUserAttributes/AdminGetUser |
| `lambda_execution_role_logging` | lambda | CloudWatch logs, SQS ReceiveMessage/DeleteMessage on Logging queue, DynamoDB PutItem on Logs table, DynamoDB Streams read on Transactions |
| `lambda_execution_role_user` | lambda | CloudWatch logs, Cognito Admin CRUD (AdminCreateUser, AdminSetUserPassword, AdminDisableUser, etc.), DynamoDB CRUD on Users table |
| `lambda_execution_role_sftp_fetch` | lambda | CloudWatch logs, Transfer DescribeServer, Secrets Manager (sftp prefix), S3 ListBucket + object operations on `transactions/*`, DynamoDB BatchWrite to Transactions, KMS |
| `lambda_execution_role_anomaly_detection` | lambda | CloudWatch logs, DynamoDB GetItem/Query on Transactions (baseline read), DynamoDB PutItem/UpdateItem on Transactions (result write), SQS SendMessage to Fraud queue + DLQ, DynamoDB Streams read on Accounts |
| `lambda_execution_role_notification` | lambda | CloudWatch logs, SQS ReceiveMessage/DeleteMessage on Fraud queue, SES SendEmail, DynamoDB GetItem/Query on Accounts + Users tables |

#### Inputs

| Name | Type | Required | Description |
|---|---|---|---|
| `vpc_id` | `string` | Yes | VPC ID from vpc-networking |
| `app_port` | `number` | Yes | Port ECS containers listen on |
| `aws_region` | `string` | Yes | Region for ARN construction |
| `project_name` | `string` | Yes | Resource naming prefix |
| `environment` | `string` | Yes | `dev` or `prod` |
| `secretsmanager_endpoint_id` | `string` | Yes | VPC endpoint ID from vpc-networking (SG association) |
| `ecr_dkr_endpoint_id` | `string` | Yes | VPC endpoint ID from vpc-networking (SG association) |
| `ecr_api_endpoint_id` | `string` | Yes | VPC endpoint ID from vpc-networking (SG association) |
| `cognito_user_pool_arn` | `string` | Yes | Full Cognito user pool ARN from auth module |
| `ses_identity_arn` | `string` | Yes | Full SES email identity ARN from auth module |

#### Outputs

**Security Group IDs (10):** `sg_alb_id`, `sg_ecs_account_primary_id`, `sg_ecs_account_secondary_id`, `sg_ecs_client_primary_id`, `sg_ecs_client_secondary_id`, `sg_rds_primary_id`, `sg_elasticache_account_id`, `sg_elasticache_client_id`, `sg_secretsmanager_endpoint_id`, `sg_ecr_endpoint_id`

**KMS Key ARNs (6):** `kms_rds_arn`, `kms_dynamodb_arn`, `kms_elasticache_arn`, `kms_s3_arn`, `kms_secrets_manager_arn`, `kms_cloudwatch_arn`

**IAM Role ARNs (10):** `iam_role_ecs_account_execution_arn`, `iam_role_ecs_account_task_arn`, `iam_role_ecs_client_execution_arn`, `iam_role_ecs_client_task_arn`, `iam_role_lambda_verification_arn`, `iam_role_lambda_logging_arn`, `iam_role_lambda_user_arn`, `iam_role_lambda_sftp_fetch_arn`, `iam_role_lambda_anomaly_detection_arn`, `iam_role_lambda_notification_arn`

#### Design Notes

- **CloudFront-only ALB ingress:** ALB accepts traffic exclusively from the CloudFront managed prefix list (`com.amazonaws.global.cloudfront.origin-facing`). This prevents WAF bypass via direct ALB DNS access. A single ingress rule spans ports 80–443 to stay within the 60-entry limit (the CloudFront prefix list contains ~45 CIDRs).
- **Per-AZ ECS security groups:** Four separate ECS SGs (Account Primary, Account Secondary, Client Primary, Client Secondary) enable AZ-granular policy without cross-AZ traffic leakage.
- **No egress on stateful services:** RDS, ElastiCache, and VPC endpoint SGs have no egress rules. Return traffic is handled by stateful connection tracking.
- **Execution vs task roles:** ECS *execution* roles are assumed by the ECS agent (before the container starts) and handle ECR pulls, Secrets Manager injection, and log group creation. ECS *task* roles are assumed by the running container and handle application-level permissions (DynamoDB, SQS).
- **IAM name-reconstruction pattern:** Security module is position 3 in the dependency order; data-layer is position 4. To avoid circular references, IAM policies reconstruct DynamoDB table names, SQS queue names, and S3 bucket names using locals that mirror the naming conventions of downstream modules.
- **KMS CloudWatch key covers SNS:** `sns.amazonaws.com` is included as a service principal in the `kms_cloudwatch` key policy so the monitoring module's SNS topic can use the same key without requiring a separate key.

---

### data-layer

**Path:** `modules/data-layer/`

Provisions all persistent data stores for the CRM: Aurora PostgreSQL 15 for relational client data, four DynamoDB tables for operational and transactional data, two ElastiCache Redis clusters for caching, and Secrets Manager secrets for all generated credentials.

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
| `random_password.rds_master` | 32-char password (no special chars) |
| `aws_secretsmanager_secret.rds_master_password` | KMS-encrypted master password secret |

**DynamoDB Tables (4):**

| Table | Hash Key | Range Key | GSI | Streams | TTL |
|---|---|---|---|---|---|
| `accounts` | `account_id` | — | `ClientIndex` (client_id) | `NEW_AND_OLD_IMAGES` | — |
| `logs` | `log_id` | `datetime` | `ClientIndex` (client_id) | — | `expires_at` (Unix epoch) |
| `users` | `user_id` | — | `EmailIndex` (email) | — | — |
| `transactions` | `transaction_id` | `timestamp` | `ClientTimeIndex` (client_id + timestamp) | `NEW_AND_OLD_IMAGES` | — |

All tables: `PAY_PER_REQUEST` billing, PITR enabled, KMS encryption, deletion protection configurable.

**ElastiCache Redis (2):**

| Cluster | Service | Node Type (default) | Auth | Failover |
|---|---|---|---|---|
| `account` | Account Service cache | `cache.t3.micro` | 64-char AUTH token (Secrets Manager) | None (single-node) |
| `client` | Client Service cache | `cache.t3.micro` | 64-char AUTH token (Secrets Manager) | None (single-node) |

Both clusters: transit encryption enabled, at-rest encryption with `kms_elasticache`, snapshot retention configurable, and Redis eviction policy set via custom parameter group to `maxmemory-policy=allkeys-lru`.

#### Inputs

| Name | Type | Required | Default | Description |
|---|---|---|---|---|
| `project_name` | `string` | Yes | — | Resource naming prefix |
| `environment` | `string` | Yes | — | `dev` or `prod` |
| `availability_zones` | `list(string)` | Yes | — | 2 AZs (index 0 = AZ-1a, index 1 = AZ-1b) |
| `private_db_subnet_1_id` | `string` | Yes | — | Primary private DB subnet |
| `private_db_subnet_2_id` | `string` | Yes | — | Standby private DB subnet |
| `sg_rds_primary_id` | `string` | Yes | — | Security group ID for Aurora |
| `sg_elasticache_account_id` | `string` | Yes | — | Security group ID for Account Redis |
| `sg_elasticache_client_id` | `string` | Yes | — | Security group ID for Client Redis |
| `kms_rds_arn` | `string` | Yes | — | KMS key for RDS encryption |
| `kms_dynamodb_arn` | `string` | Yes | — | KMS key for DynamoDB encryption |
| `kms_elasticache_arn` | `string` | Yes | — | KMS key for ElastiCache encryption |
| `kms_secrets_manager_arn` | `string` | Yes | — | KMS key for Secrets Manager |
| `create_rds_cluster` | `bool` | No | `true` | Set `false` on free-tier AWS accounts (Aurora requires `WithExpressConfiguration`) |
| `rds_instance_class` | `string` | Yes | — | Instance class (e.g. `db.t3.medium` for dev, `db.r6g.large` for prod) |
| `rds_backup_retention_days` | `number` | Yes | — | Backup retention (min 7 dev, 30 prod) |
| `rds_database_name` | `string` | Yes | — | Initial PostgreSQL database name |
| `rds_deletion_protection` | `bool` | Yes | — | Deletion protection (set `false` only for `terraform destroy` in dev) |
| `rds_skip_final_snapshot` | `bool` | Yes | — | Skip final snapshot on destroy |
| `elasticache_node_type` | `string` | Yes | — | Node type (e.g. `cache.t3.micro`, `cache.r6g.large`) |
| `elasticache_snapshot_retention_days` | `number` | Yes | — | Redis snapshot retention |
| `dynamodb_deletion_protection` | `bool` | Yes | — | Enable deletion protection on all 4 tables |

#### Outputs

| Name | Description | Consumed By |
|---|---|---|
| `rds_cluster_endpoint` | Aurora writer endpoint | compute (Client Service env var) |
| `rds_cluster_reader_endpoint` | Aurora reader endpoint | — |
| `rds_cluster_port` | Aurora port (5432) | compute |
| `rds_cluster_database_name` | Initial database name | compute |
| `rds_cluster_identifier` | Cluster identifier | monitoring (CloudWatch alarm dimension) |
| `rds_cluster_master_username` | Master username | compute |
| `dynamodb_table_accounts_name` | Accounts table name | serverless, compute |
| `dynamodb_table_accounts_stream_arn` | Accounts table stream ARN | serverless (event source mapping) |
| `dynamodb_table_logs_name` | Logs table name | serverless |
| `dynamodb_table_users_name` | Users table name | serverless |
| `dynamodb_table_transactions_name` | Transactions table name | serverless, compute |
| `dynamodb_table_transactions_stream_arn` | Transactions table stream ARN | serverless (event source mapping) |
| `elasticache_account_primary_endpoint_address` | Account Redis endpoint | compute |
| `elasticache_account_port` | Account Redis port (6379) | compute |
| `elasticache_account_cluster_id` | Account Redis replication group ID | monitoring (alarm dimension) |
| `elasticache_client_primary_endpoint_address` | Client Redis endpoint | compute |
| `elasticache_client_port` | Client Redis port (6379) | compute |
| `secret_rds_master_password_arn` | RDS password secret ARN | compute (ECS task secrets injection) |
| `secret_redis_account_auth_arn` | Account Redis AUTH token ARN | compute (ECS task secrets injection) |
| `secret_redis_client_auth_arn` | Client Redis AUTH token ARN | compute (ECS task secrets injection) |

#### Design Notes

- **TLS enforced at DB level:** `rds.force_ssl=1` in the cluster parameter group rejects connections without TLS regardless of application configuration.
- **No special characters in passwords:** `random_password` resources set `special = false`. This avoids shell escaping issues when credentials are passed as environment variables.
- **ElastiCache single-node by design:** No automatic failover is configured. Services must handle cache misses gracefully by falling back to DynamoDB/RDS. Adding failover requires `automatic_failover_enabled = true` and `multi_az_enabled = true` plus an additional node.
- **TTL dual-field pattern on Logs table:** The `datetime` field (ISO 8601 string) is the human-readable range key. The `expires_at` field (Unix epoch integer) is the DynamoDB TTL attribute. The Logging Lambda **must** write both fields on every PutItem. Providing `expires_at` as an ISO string silently fails TTL — items never expire.
- **`create_rds_cluster` flag:** Free-tier AWS accounts reject Aurora cluster creation without `WithExpressConfiguration`. Set this variable to `false` to skip Aurora and run Account/Client Services against DynamoDB only until the account is upgraded.

---

### storage

**Path:** `modules/storage/`

Creates four S3 buckets with distinct retention and access patterns. All buckets block public access. Three use SSE-KMS with the shared S3 customer-managed key. The ALB logs bucket uses SSE-AES256 because the ALB service cannot write to KMS-encrypted buckets.

#### Resources

| Bucket | Logical Name | Encryption | Versioning | Lifecycle | Notes |
|---|---|---|---|---|---|
| SFTP transactions | `sftp` | SSE-KMS | Enabled | Abort incomplete multipart (7d); expire `transactions/` objects (90d) | Transfer Family writes here |
| KYC documents | `documents` | SSE-KMS | Enabled | None (indefinite retention) | Verification Lambda uploads here |
| Frontend SPA | `frontend` | SSE-KMS | Enabled | None | Private; served via CloudFront OAC only |
| ALB access logs | `alb_logs` | SSE-AES256 | None | Expire logs (90d) | ALB limitation: no KMS |

#### Inputs

| Name | Type | Required | Description |
|---|---|---|---|
| `project_name` | `string` | Yes | Resource naming prefix |
| `environment` | `string` | Yes | `dev` or `prod` |
| `kms_s3_arn` | `string` | Yes | KMS key ARN for SSE-KMS buckets (from security module) |

#### Outputs

| Name | Description | Consumed By |
|---|---|---|
| `s3_sftp_bucket_name` | SFTP bucket name | serverless, sftp-pipeline |
| `s3_sftp_bucket_arn` | SFTP bucket ARN | sftp-pipeline (IAM scoping) |
| `s3_documents_bucket_name` | Documents bucket name | serverless (Verification Lambda env var) |
| `s3_documents_bucket_arn` | Documents bucket ARN | — |
| `s3_frontend_bucket_id` | Frontend bucket ID (name) | cdn (OAC association) |
| `s3_frontend_bucket_arn` | Frontend bucket ARN | cdn (bucket policy scoping) |
| `s3_frontend_bucket_domain_name` | Frontend bucket **regional** domain name | cdn (CloudFront origin — must use regional form for OAC) |
| `alb_logs_bucket_name` | ALB logs bucket name | compute (ALB access logs config) |

#### Design Notes

- **Regional domain name for OAC:** `s3_frontend_bucket_domain_name` outputs `bucket_regional_domain_name` (not `bucket_domain_name`). CloudFront Origin Access Control requires the regional form (`s3.ap-southeast-1.amazonaws.com`); the global form (`s3.amazonaws.com`) causes 403 errors.
- **ALB logs bucket policy:** Uses `data.aws_elb_service_account.main` to resolve the regional ELB service account ARN dynamically. This avoids hardcoding region-specific account IDs. The bucket policy includes a `SourceAccount` condition to prevent confused-deputy attacks.
- **SFTP lifecycle scope:** The 90-day expiration rule targets only the `transactions/` prefix. Objects outside this prefix are not expired. The SFTP Fetch Lambda must respect the `transactions/incoming/` key prefix convention or objects will accumulate outside the lifecycle rule scope.
- **No static website hosting:** The frontend bucket is fully private. CloudFront handles all web delivery. S3 403 AccessDenied responses (returned for private buckets on missing keys) are remapped to `/index.html` in the CDN module.

---

### serverless

**Path:** `modules/serverless/`

Implements the event-driven backend. Orchestrates six Lambda functions, three SQS queues, EventBridge rules for scheduling and event routing, and DynamoDB stream event source mappings. All Lambda functions run outside the VPC and reach AWS services via public endpoints.

#### Resources

**Lambda Functions (6):**

| Function | Runtime | Memory | Timeout | Trigger | Key Environment Variables |
|---|---|---|---|---|---|
| `verification` | Python 3.12 | 256 MB | 30s | ALB (path-based) | `COGNITO_USER_POOL_ID`, `SES_SENDER_EMAIL`, `S3_DOCUMENTS_BUCKET` |
| `logging` | Python 3.12 | 128 MB | 5s | SQS (Logging queue, batch 10) + DynamoDB Transactions stream | `DYNAMODB_TABLE_LOGS` |
| `user` | Python 3.12 | 128 MB | 10s | ALB (path-based) | `COGNITO_USER_POOL_ID`, `DYNAMODB_TABLE_USERS` |
| `sftp_fetch` | Java 17 | 1024 MB | 300s | EventBridge (schedule) | `S3_SFTP_BUCKET`, `S3_INCOMING_PREFIX`, `S3_PROCESSED_PREFIX`, `DYNAMODB_TABLE_TRANSACTIONS`, `AWS_REGION` |
| `anomaly_detection` | Python 3.12 | 256 MB | 30s | EventBridge (transaction-for-review event) + DynamoDB Accounts stream | `DYNAMODB_TABLE_TRANSACTIONS`, `SQS_FRAUD_NOTIFICATION_QUEUE_URL` |
| `notification` | Python 3.12 | 128 MB | 10s | SQS (Fraud Notification queue, batch 1) | `SES_SENDER_EMAIL`, `DYNAMODB_TABLE_ACCOUNTS`, `DYNAMODB_TABLE_USERS` |

**SQS Queues (3):**

| Queue | Retention | Visibility Timeout | DLQ | Max Receive Count |
|---|---|---|---|---|
| `logging` | 4 days | 30s | None | — |
| `fraud_notification` | 14 days | 60s | `fraud_notification_dlq` | 3 |
| `fraud_notification_dlq` | 14 days | — | — | — |

**EventBridge Rules (2):**

| Rule | Pattern | Target |
|---|---|---|
| `sftp_schedule` | Cron/rate schedule (configurable, default `rate(1 hour)`) | SFTP Fetch Lambda |
| `transaction_review` | `source = "crm.sftp-fetch"`, `detail-type = "transaction-for-review"` | Anomaly Detection Lambda |

**DynamoDB Stream Event Source Mappings (2):**

| Stream | Consumer | On-Failure |
|---|---|---|
| `transactions` stream | Logging Lambda | None |
| `accounts` stream | Anomaly Detection Lambda | Fraud Notification DLQ |

#### Inputs

| Name | Type | Required | Default | Description |
|---|---|---|---|---|
| `aws_region` | `string` | Yes | — | AWS region |
| `project_name` | `string` | Yes | — | Resource naming prefix |
| `environment` | `string` | Yes | — | `dev` or `prod` |
| `iam_role_lambda_*_arn` | `string` | Yes | — | IAM role ARN for each of the 6 Lambda functions (from security module) |
| `dynamodb_table_accounts_name` | `string` | Yes | — | Accounts table name |
| `dynamodb_table_logs_name` | `string` | Yes | — | Logs table name |
| `dynamodb_table_users_name` | `string` | Yes | — | Users table name |
| `dynamodb_table_transactions_name` | `string` | Yes | — | Transactions table name |
| `dynamodb_stream_transactions_arn` | `string` | Yes | — | Transactions stream ARN (event source mapping) |
| `dynamodb_stream_accounts_arn` | `string` | Yes | — | Accounts stream ARN (event source mapping) |
| `s3_sftp_bucket_name` | `string` | Yes | — | SFTP S3 bucket name |
| `s3_documents_bucket_name` | `string` | Yes | — | Documents S3 bucket name |
| `cognito_user_pool_id` | `string` | Yes | — | Cognito user pool ID |
| `ses_sender_email` | `string` | Yes | — | Verified SES sender email |
| `kms_cloudwatch_arn` | `string` | Yes | — | KMS key for Lambda CloudWatch log groups |
| `lambda_log_retention_days` | `number` | No | `365` | CloudWatch log retention in days |
| `sftp_schedule_expression` | `string` | No | `rate(1 hour)` | EventBridge schedule for SFTP fetch |
| `lambda_sftp_fetch_jar_path` | `string` | Yes | — | Path to built Java fat JAR (relative to `infrastructure/terraform/`) |
| `s3_incoming_prefix` | `string` | No | `transactions/incoming/` | S3 prefix for new CSV files |
| `s3_processed_prefix` | `string` | No | `transactions/processed/` | S3 prefix for processed CSV files |
| `lambda_reserved_concurrency` | `map(number)` | No | `-1` per function | Reserved concurrency per function (`-1` = unreserved) |

#### Outputs

| Name | Description | Consumed By |
|---|---|---|
| `sqs_queue_logging_url` | Logging queue URL | compute (ECS task env var `SQS_QUEUE_LOGGING_URL`) |
| `sqs_fraud_notification_queue_name` | Fraud queue name | monitoring (alarm dimension) |
| `sqs_fraud_notification_dlq_name` | Fraud DLQ name | monitoring (alarm dimension) |
| `lambda_verification_arn` | Verification Lambda ARN | compute (ALB target group attachment) |
| `lambda_user_arn` | User Lambda ARN | compute (ALB target group attachment) |
| `lambda_verification_function_name` | Verification Lambda name | monitoring (alarm dimension) |
| `lambda_anomaly_detection_function_name` | Anomaly Detection Lambda name | monitoring (alarm dimension) |
| `lambda_notification_function_name` | Notification Lambda name | monitoring (alarm dimension) |
| `lambda_logging_function_name` | Logging Lambda name | monitoring (alarm dimension) |

#### Design Notes

- **VPC-free Lambdas:** All six functions run outside the VPC. They access DynamoDB, SQS, SES, Cognito, S3, and EventBridge via public AWS endpoints. VPC placement is not required and would add cold-start latency.
- **Placeholder deployments:** All functions share a generated `placeholder.zip` (a minimal `index.py`) until real code is deployed via CI/CD. `publish = true` creates a numbered version on each deploy, enabling traffic-shifting aliases (canary deployments).
- **JAR fallback:** The SFTP Fetch Lambda uses `fileexists()` to check for the Java fat JAR at `lambda_sftp_fetch_jar_path`. If the JAR is absent (e.g. first apply before Maven build), the function falls back to the placeholder zip. Build with `mvn clean package -Plambda` and set `lambda_sftp_fetch_jar_path` in `terraform.tfvars`.
- **Logging queue has no DLQ:** Audit log events are best-effort. A DLQ on the logging queue would cause unbounded message accumulation if the Logging Lambda fails. Failed messages expire after 4 days.
- **Notification batch size = 1:** The Fraud Notification queue uses `batch_size = 1` so a single failed SES send does not block alert delivery for other agents.
- **Transactions stream → Logging Lambda:** DynamoDB stream events from the Transactions table are consumed by the Logging Lambda to record every transaction write as an audit log entry in the Logs table.
- **Accounts stream → Anomaly Detection Lambda:** Account-level DynamoDB stream events trigger the Anomaly Detection Lambda. Permanently failed batches (after retry exhaustion) are routed to the Fraud DLQ via `on_failure` destination for manual investigation.

---

### sftp-pipeline

**Path:** `modules/sftp-pipeline/`

Implements the external SFTP ingestion endpoint using AWS Transfer Family. Core banking systems (or test clients) upload CSV transaction files to a managed SFTP server. Transfer Family writes files directly to S3 under `transactions/incoming/`, where the SFTP Fetch Lambda (in the **serverless** module) picks them up for processing.

#### Resources

| Resource Type | Logical Name | Purpose |
|---|---|---|
| `aws_cloudwatch_log_group` | `transfer` | Transfer Family structured access and error logs (JSON format) |
| `aws_iam_role` | `transfer_logging` | Allows Transfer Family to write CloudWatch logs |
| `aws_iam_role_policy` | `transfer_logging` | Grants `logs:CreateLogStream` and `logs:PutLogEvents` |
| `aws_iam_role` | `transfer_s3_access` | Allows Transfer Family to write files to S3 on behalf of the SFTP user |
| `aws_iam_role_policy` | `transfer_s3_access` | Scoped S3 + KMS access (`transactions/*` prefix only) |
| `aws_transfer_server` | `sftp` | Managed SFTP server (PUBLIC endpoint, SERVICE_MANAGED identity) |
| `aws_transfer_user` | `bank_upload` | SFTP user with logical home directory (`/<bucket>/transactions/incoming`) |
| `aws_transfer_ssh_key` | `bank_upload` | SSH public key for the SFTP user |

#### Inputs

| Name | Type | Required | Default | Description |
|---|---|---|---|---|
| `project_name` | `string` | Yes | — | Resource naming prefix |
| `environment` | `string` | Yes | — | `dev` or `prod` |
| `aws_region` | `string` | Yes | — | AWS region |
| `s3_sftp_bucket_name` | `string` | Yes | — | SFTP S3 bucket name (from storage module) |
| `s3_sftp_bucket_arn` | `string` | Yes | — | SFTP S3 bucket ARN (for IAM scoping) |
| `kms_cloudwatch_arn` | `string` | Yes | — | KMS key for Transfer Family CloudWatch logs |
| `kms_s3_arn` | `string` | Yes | — | KMS key for S3 SSE-KMS (Transfer Family must decrypt existing and encrypt new objects) |
| `sftp_transfer_user_name` | `string` | No | `bankupload` | SFTP username for the external system |
| `sftp_user_ssh_public_key` | `string` | Yes | — | SSH public key (`ssh-rsa AAAA...` format) — **sensitive** |
| `lambda_log_retention_days` | `number` | No | `365` | CloudWatch log retention in days |

#### Outputs

| Name | Description |
|---|---|
| `transfer_server_endpoint` | SFTP endpoint hostname (`s-xxxx.server.transfer.ap-southeast-1.amazonaws.com`) |
| `transfer_server_id` | Transfer Family server ID |
| `transfer_user_name` | SFTP username for the external system configuration |

#### Design Notes

- **Home directory scoping:** The SFTP user's logical home directory is mapped to `/<bucket>/transactions/incoming`. Users cannot navigate outside this prefix; they cannot list the bucket root or access other directories.
- **S3 IAM scoping:** The Transfer Family S3 access role grants `s3:ListBucket` on the bucket root (required for Transfer Family directory navigation) and `PutObject/GetObject/DeleteObject` scoped to the `transactions/*` prefix only.
- **SSH public key authentication:** Password authentication is not enabled. The SSH public key is marked `sensitive = true` in Terraform. Set `sftp_user_ssh_public_key` in `terraform.tfvars` (not in version control).
- **SERVICE_MANAGED identity:** Transfer Family manages user identity natively. A custom Lambda authenticator is not required for this use case.
- **Terminal module:** Nothing depends on sftp-pipeline outputs. The SFTP Fetch Lambda in the **serverless** module references the S3 bucket name directly (passed from root via `module.storage.s3_sftp_bucket_name`), not from a sftp-pipeline output.

---

### compute

**Path:** `modules/compute/`

Provisions the containerized application tier: ECR repositories, a shared ECS Fargate cluster, four ECS services (Account and Client across two AZs), an internet-facing ALB with path-based routing, and CPU-targeted auto-scaling on all four services. Also attaches Verification and User Lambda functions as ALB targets for specialized API endpoints.

#### Resources

**ECR Repositories (2):**

| Repository | Logical Name | Tags | Scan |
|---|---|---|---|
| Account Service | `account_service` | Immutable | Scan on push |
| Client Service | `client_service` | Immutable | Scan on push |

Both repositories: lifecycle policy retains 10 most recent images; older untagged images are expired automatically.

**ECS:**

| Resource | Logical Name | Purpose |
|---|---|---|
| `aws_ecs_cluster` | `main` | Shared cluster with Container Insights enabled |
| `aws_ecs_cluster_capacity_providers` | `main` | FARGATE only (FARGATE_SPOT excluded for stability) |
| `aws_ecs_task_definition` | `account` | Account Service — DynamoDB + Redis; no RDS |
| `aws_ecs_task_definition` | `client` | Client Service — RDS + Redis; no DynamoDB |
| `aws_ecs_service` | `account_primary` | Account Service in AZ-1a (private_app_subnet_1) |
| `aws_ecs_service` | `account_secondary` | Account Service in AZ-1b (private_app_subnet_2) |
| `aws_ecs_service` | `client_primary` | Client Service in AZ-1a (private_app_subnet_1) |
| `aws_ecs_service` | `client_secondary` | Client Service in AZ-1b (private_app_subnet_2) |

**ALB and Routing:**

| Resource | Purpose |
|---|---|
| `aws_lb.main` | Internet-facing ALB in public subnets; S3 access logs enabled |
| `aws_lb_target_group.account` | IP-based target group for Account ECS tasks |
| `aws_lb_target_group.client` | IP-based target group for Client ECS tasks |
| `aws_lb_target_group.verification_lambda` | Lambda target group for Verification function |
| `aws_lb_target_group.user_lambda` | Lambda target group for User function |
| `aws_lb_listener.http` | HTTP:80 — 404 default (or HTTPS redirect when `domain_name` set) |
| `aws_lb_listener.https` | HTTPS:443 — TLS 1.3 preferred (created only when `domain_name` set) |

**ALB Routing Rules (path-based, evaluated in priority order):**

| Priority | Path Pattern | Target | Notes |
|---|---|---|---|
| 100 | `/api/accounts/*` | Account Service ECS | High priority — no overlap with client routes |
| 150 | `/api/clients/*/verify` | Verification Lambda | Must evaluate before `/api/clients/*` |
| 200 | `/api/clients/*` | Client Service ECS | General client path |
| 300 | `/api/users/*` | User Lambda | Admin user management |

**Auto-Scaling (4 services):**

All four ECS services have `aws_appautoscaling_target` + `aws_appautoscaling_policy` (target-tracking, 60% CPU, scale-out cooldown 60s, scale-in cooldown 300s).

#### Inputs

| Name | Type | Required | Default | Description |
|---|---|---|---|---|
| `aws_region` | `string` | Yes | — | AWS region |
| `project_name` | `string` | Yes | — | Resource naming prefix |
| `environment` | `string` | Yes | — | `dev` or `prod` |
| `app_port` | `number` | Yes | — | Port ECS containers listen on |
| `vpc_id` | `string` | Yes | — | VPC ID |
| `public_subnet_1_id` / `public_subnet_2_id` | `string` | Yes | — | Public subnet IDs for ALB |
| `private_app_subnet_1_id` / `private_app_subnet_2_id` | `string` | Yes | — | Private app subnet IDs for ECS tasks |
| `sg_alb_id` | `string` | Yes | — | ALB security group |
| `sg_ecs_account_primary_id` / `sg_ecs_account_secondary_id` | `string` | Yes | — | Account ECS SGs per AZ |
| `sg_ecs_client_primary_id` / `sg_ecs_client_secondary_id` | `string` | Yes | — | Client ECS SGs per AZ |
| `iam_role_ecs_account_execution_arn` / `iam_role_ecs_account_task_arn` | `string` | Yes | — | Account Service IAM roles |
| `iam_role_ecs_client_execution_arn` / `iam_role_ecs_client_task_arn` | `string` | Yes | — | Client Service IAM roles |
| `rds_cluster_endpoint` | `string` | Yes | — | Aurora writer endpoint (Client Service) |
| `rds_cluster_port` | `number` | Yes | — | Aurora port |
| `rds_database_name` | `string` | Yes | — | Database name |
| `rds_master_username` | `string` | Yes | — | Aurora master username |
| `dynamodb_table_accounts_name` | `string` | Yes | — | Accounts table name (Account Service) |
| `dynamodb_table_transactions_name` | `string` | Yes | — | Transactions table name (Account Service) |
| `elasticache_account_endpoint` / `elasticache_account_port` | `string/number` | Yes | — | Account Redis endpoint and port |
| `elasticache_client_endpoint` / `elasticache_client_port` | `string/number` | Yes | — | Client Redis endpoint and port |
| `secret_rds_master_password_arn` | `string` | Yes | — | RDS password ARN (Secrets Manager injection) |
| `secret_redis_account_auth_arn` | `string` | Yes | — | Account Redis AUTH token ARN |
| `secret_redis_client_auth_arn` | `string` | Yes | — | Client Redis AUTH token ARN |
| `cognito_user_pool_id` | `string` | Yes | — | Cognito pool ID for JWKS URL construction |
| `kms_s3_arn` | `string` | Yes | — | KMS key for ECR repository encryption |
| `kms_cloudwatch_arn` | `string` | Yes | — | KMS key for ECS CloudWatch log groups |
| `ecs_task_cpu` | `number` | No | `256` | CPU units (256 = 0.25 vCPU) |
| `ecs_task_memory` | `number` | No | `512` | Memory in MiB |
| `container_image_account` | `string` | No | `public.ecr.aws/docker/library/httpd:2.4` | Account Service image URI |
| `container_image_client` | `string` | No | `public.ecr.aws/docker/library/httpd:2.4` | Client Service image URI |
| `health_check_path` | `string` | No | `/health` | ALB health check path |
| `ecs_log_retention_days` | `number` | No | `365` | CloudWatch log retention |
| `alb_deletion_protection` | `bool` | No | `false` | ALB deletion protection (`true` for prod) |
| `sqs_queue_logging_url` | `string` | Yes | — | Logging queue URL (from serverless module) |
| `domain_name` | `string` | No | `""` | Custom domain — enables HTTPS listener and redirect |
| `acm_cert_alb_arn` | `string` | No | `""` | ACM certificate ARN for HTTPS listener |
| `lambda_verification_arn` | `string` | Yes | — | Verification Lambda ARN |
| `lambda_user_arn` | `string` | Yes | — | User Lambda ARN |
| `alb_logs_bucket_name` | `string` | Yes | — | S3 bucket for ALB access logs |
| `ecs_min_capacity` | `number` | No | `1` | Minimum tasks per service (auto-scaling) |
| `ecs_max_capacity` | `number` | No | `3` | Maximum tasks per service (auto-scaling) |

#### Outputs

| Name | Description | Consumed By |
|---|---|---|
| `ecs_cluster_name` | ECS cluster name | monitoring (alarm dimension) |
| `alb_dns_name` | ALB DNS name | cdn (CloudFront API origin) |
| `alb_zone_id` | ALB hosted zone ID | cdn (Route 53 alias records) |
| `alb_arn_suffix` | ALB ARN suffix | monitoring (CloudWatch alarm dimension) |
| `alb_arn` | Full ALB ARN | — |
| `ecr_repo_account_service_url` | Account ECR repo URL | CI/CD (docker push) |
| `ecr_repo_client_service_url` | Client ECR repo URL | CI/CD (docker push) |
| `ecs_account_primary_service_name` | Account primary ECS service name | monitoring |
| `ecs_client_primary_service_name` | Client primary ECS service name | monitoring |

#### Design Notes

- **Multi-AZ ECS pattern:** Both primary and secondary services for each application register into the same ALB target group. The ALB distributes traffic across all healthy tasks regardless of AZ. `force_new_deployment = true` ensures task replacement when task definitions change.
- **Service data separation:** Account Service task definitions include DynamoDB and Redis environment variables only — no RDS references. Client Service includes RDS and Redis only — no DynamoDB references. Cross-service data access is not permitted at the task definition level.
- **Secrets injection via ECS:** Sensitive values (RDS password, Redis AUTH tokens) are injected via the ECS `secrets` block using Secrets Manager ARNs. The ECS execution role fetches and injects values at task start. Containers never see plaintext credentials via environment variables.
- **SQS injection:** `SQS_QUEUE_LOGGING_URL` is passed as an environment variable to both task definitions, sourced from the serverless module output. Every authenticated request triggers an async log publish to this queue.
- **FARGATE_SPOT excluded:** Spot interruptions are incompatible with the zero-downtime SLA. All tasks run on on-demand FARGATE capacity only.
- **Placeholder images:** Default `container_image_*` values point to a public Apache HTTPD image for bootstrapping. Override with ECR image URIs in `terraform.tfvars` once images are built and pushed.

---

### cdn

**Path:** `modules/cdn/`

Delivers the React SPA via CloudFront with WAF protection. Manages two origins (private S3 frontend via Origin Access Control, ALB API backend), path-based cache behaviors, SPA error page remapping for client-side routing, optional custom domain with Route 53 alias records, and a WAF Web ACL with four managed and custom rules.

#### Resources

| Resource Type | Logical Name | Purpose |
|---|---|---|
| `aws_s3_bucket` | `cloudfront_logs` | CloudFront access log delivery bucket (AES256, 90-day expiration) |
| `aws_s3_bucket_acl` | `cloudfront_logs` | `log-delivery-write` ACL — grants S3 Log Delivery group write access |
| `aws_cloudfront_origin_access_control` | `frontend` | OAC for private S3 origin (SigV4 signing, all requests signed) |
| `aws_wafv2_web_acl` | `cloudfront` | WAF Web ACL (4 rules; created in us-east-1 via provider alias) |
| `aws_cloudfront_distribution` | `main` | CloudFront distribution — dual origin, path-based behaviors |
| `aws_s3_bucket_policy` | `frontend` | Grants CloudFront OAC `s3:GetObject` on frontend bucket |
| `aws_route53_record` | `apex` | Alias record for apex domain → CloudFront (conditional) |
| `aws_route53_record` | `www` | Alias record for www subdomain → CloudFront (conditional) |

**WAF Rules (in priority order):**

| Priority | Rule | Type | Action |
|---|---|---|---|
| 10 | `AWSManagedRulesCommonRuleSet` | Managed | Block (per-rule actions respected) |
| 20 | `AWSManagedRulesKnownBadInputsRuleSet` | Managed | Block |
| 30 | `AWSManagedRulesSQLiRuleSet` | Managed | Block |
| 40 | IP Rate Limit | Custom rate-based | Block requests > 2000/5min from single IP |

**CloudFront Cache Behaviors:**

| Path Pattern | Origin | Cache Policy | Notes |
|---|---|---|---|
| `/api/*` | ALB | CachingDisabled + AllViewerExceptHostHeader | No caching; strips Host header to prevent ALB routing issues |
| `*` (default) | S3 (via OAC) | CachingOptimized | Serve fingerprinted static assets |

#### Inputs

| Name | Type | Required | Default | Description |
|---|---|---|---|---|
| `project_name` | `string` | Yes | — | Resource naming prefix |
| `environment` | `string` | Yes | — | `dev` or `prod` |
| `aws_region` | `string` | Yes | — | AWS region (for tagging) |
| `s3_frontend_bucket_id` | `string` | Yes | — | Frontend bucket ID (for OAC association) |
| `s3_frontend_bucket_arn` | `string` | Yes | — | Frontend bucket ARN (for bucket policy scoping) |
| `s3_frontend_bucket_domain_name` | `string` | Yes | — | Frontend bucket **regional** domain name (must be `bucket_regional_domain_name`) |
| `alb_dns_name` | `string` | Yes | — | ALB DNS name for CloudFront API origin |
| `domain_name` | `string` | No | `""` | Custom domain (e.g. `crm.example.com`) — empty disables aliases and ACM cert |
| `cloudfront_price_class` | `string` | No | `PriceClass_All` | Edge location coverage (`PriceClass_100`, `PriceClass_200`, `PriceClass_All`) |
| `acm_cert_cloudfront_arn` | `string` | No | `""` | ACM certificate ARN in us-east-1 (required when `domain_name` set) |
| `route53_zone_id` | `string` | No | `""` | Route 53 zone ID for alias records (required when `domain_name` set) |

#### Outputs

| Name | Description | Consumed By |
|---|---|---|
| `cloudfront_distribution_id` | Distribution ID | CI/CD (cache invalidation on deploy) |
| `cloudfront_distribution_arn` | Distribution ARN | monitoring |
| `cloudfront_domain_name` | Default CloudFront domain (e.g. `d1234.cloudfront.net`) | DNS configuration, testing |
| `waf_web_acl_arn` | WAF Web ACL ARN | monitoring |

#### Design Notes

- **WAF must be in us-east-1:** CloudFront-scoped WAF Web ACLs (`scope = "CLOUDFRONT"`) can only be created in `us-east-1` regardless of the CloudFront distribution's region. The `aws.us_east_1` provider alias is required in both the root module and this module's `providers` block.
- **OAC vs OAI:** This module uses Origin Access Control (OAC) — the current AWS standard — not the legacy Origin Access Identity (OAI). OAC uses SigV4 request signing. The bucket policy condition key is `AWS:SourceArn` (capital AWS); lowercase `aws:SourceArn` silently fails to match and causes 403 errors from CloudFront.
- **Host header stripping on ALB origin:** The `/api/*` behavior uses `AllViewerExceptHostHeader` to strip the `Host` header before forwarding to the ALB. Forwarding the `Host` header causes the ALB to reject requests that don't match its configured domain name.
- **CloudFront log bucket ACL:** The log delivery bucket requires `BucketOwnerPreferred` ownership controls and `log-delivery-write` ACL. CloudFront log delivery uses S3 ACLs (not bucket policies) and does not support KMS encryption.
- **Conditional resources:** Route 53 alias records (`apex`, `www`) are created only when both `domain_name != ""` and `route53_zone_id != ""`. The HTTPS-only viewer protocol policy on both cache behaviors is applied only when a custom domain is configured.
- **WAF logging disabled:** WAF logging (`aws_wafv2_web_acl_logging_configuration`) is not configured. The organization SCP denies `logs:CreateLogGroup` in `us-east-1`, which blocks WAF log group creation. The WAF is fully operational; only access log export is disabled.

---

### monitoring

**Path:** `modules/monitoring/`

Terminal observability module. Creates CloudTrail for API-level audit logging, VPC Flow Logs for network-level visibility, an SNS alarm topic, and fifteen CloudWatch alarms spanning ECS, ALB, RDS, DynamoDB (four tables), ElastiCache, SQS, and Lambda. Depends on the outputs of all other modules for alarm dimensions but nothing depends on monitoring outputs.

#### Resources

**CloudTrail:**

| Resource | Purpose |
|---|---|
| `aws_s3_bucket.cloudtrail` | Long-term CloudTrail log storage (AES256, 365-day lifecycle) |
| `aws_s3_bucket_policy.cloudtrail` | Allows CloudTrail to write logs to S3 |
| `aws_cloudwatch_log_group.cloudtrail` | Operational CloudTrail log group (365-day retention, KMS) |
| `aws_iam_role.cloudtrail_cw` | Allows CloudTrail to assume role for CloudWatch delivery |
| `aws_cloudtrail.main` | Multi-region trail; log file validation enabled; S3 + CloudWatch delivery |

**VPC Flow Logs:**

| Resource | Purpose |
|---|---|
| `aws_cloudwatch_log_group.vpc_flow_logs` | VPC Flow Log group (365-day retention, KMS) |
| `aws_iam_role.vpc_flow_logs` | Allows VPC Flow Logs service to write to CloudWatch |
| `aws_flow_log.vpc` | Captures ALL traffic (ACCEPT + REJECT) to CloudWatch |

**Alarms (15):**

| Alarm | Metric | Threshold | Evaluation |
|---|---|---|---|
| `ecs_account_cpu_high` | ECS Account CPU | > 80% | 2 periods of 60s |
| `ecs_client_cpu_high` | ECS Client CPU | > 80% | 2 periods of 60s |
| `alb_5xx_errors` | ALB HTTPCode_ELB_5XX_Count | > 10 | 1 period of 60s |
| `alb_unhealthy_hosts` | ALB UnHealthyHostCount | >= 1 | 2 periods of 60s |
| `rds_cpu_high` | Aurora CPU | > 80% | 3 periods of 60s |
| `rds_connections_high` | Aurora DatabaseConnections | > 80 | 2 periods of 60s |
| `ddb_system_errors` (×4) | DynamoDB SystemErrors per table | >= 1 | 1 period of 60s |
| `cache_cpu_high` | ElastiCache Account EngineCPU | > 80% | 2 periods of 60s |
| `sqs_fraud_queue_depth` | Fraud queue ApproximateNumberOfMessagesVisible | > 100 | 1 period of 60s |
| `sqs_fraud_dlq` | Fraud DLQ NumberOfMessagesReceived | >= 1 | 1 period of 60s |
| `lambda_verification_errors` | Verification Lambda Errors | >= 1 | 1 period of 60s |
| `lambda_anomaly_errors` | Anomaly Detection Lambda Errors | >= 1 | 1 period of 60s |
| `lambda_anomaly_duration` | Anomaly Detection Lambda Duration (p99) | > 25,000 ms | 1 period of 60s |
| `lambda_notification_errors` | Notification Lambda Errors | >= 1 | 1 period of 60s |
| `lambda_logging_errors` | Logging Lambda Errors | >= 5 | 1 period of 60s |

#### Inputs

| Name | Type | Required | Default | Description |
|---|---|---|---|---|
| `aws_region` | `string` | Yes | — | AWS region |
| `project_name` | `string` | Yes | — | Resource naming prefix |
| `environment` | `string` | Yes | — | `dev` or `prod` |
| `vpc_id` | `string` | Yes | — | VPC ID for Flow Logs |
| `ecs_cluster_name` | `string` | Yes | — | ECS cluster name (alarm dimension) |
| `ecs_account_service_name` | `string` | Yes | — | Account Service name (alarm dimension) |
| `ecs_client_service_name` | `string` | Yes | — | Client Service name (alarm dimension) |
| `alb_arn_suffix` | `string` | Yes | — | ALB ARN suffix — use `arn_suffix` output, not full ARN |
| `rds_cluster_identifier` | `string` | Yes | — | Aurora cluster identifier (alarm dimension) |
| `dynamodb_table_names` | `list(string)` | Yes | — | All 4 table names for SystemErrors alarms (`for_each`) |
| `elasticache_account_cluster_id` | `string` | Yes | — | Account Redis replication group ID (alarm dimension) |
| `sqs_fraud_queue_name` | `string` | Yes | — | Fraud Notification queue name |
| `sqs_fraud_dlq_name` | `string` | Yes | — | Fraud DLQ name |
| `lambda_verification_name` | `string` | Yes | — | Verification Lambda function name |
| `lambda_anomaly_detection_name` | `string` | Yes | — | Anomaly Detection Lambda function name |
| `lambda_notification_name` | `string` | Yes | — | Notification Lambda function name |
| `lambda_logging_name` | `string` | Yes | — | Logging Lambda function name |
| `kms_cloudwatch_arn` | `string` | Yes | — | KMS key for CloudWatch log groups and SNS topic |
| `kms_s3_arn` | `string` | Yes | — | KMS key for CloudTrail S3 logs (reference only) |
| `alarm_email` | `string` | No | `""` | Email for SNS alarm subscription (empty = no subscription) |

#### Outputs

| Name | Description |
|---|---|
| `sns_alarms_topic_arn` | SNS alarm topic ARN (for compliance reference or additional subscriptions) |
| `cloudtrail_arn` | CloudTrail ARN (for compliance reference) |

#### Design Notes

- **Multi-region CloudTrail:** `is_multi_region_trail = true` (CKV_AWS_67) captures API calls from all regions, not just ap-southeast-1. Log file validation (`enable_log_file_validation = true`) detects post-delivery tampering (CKV_AWS_324).
- **CloudTrail S3 encryption:** KMS encryption on the CloudTrail S3 bucket is not configured in this module. Enabling it requires granting `cloudtrail.amazonaws.com` as a service principal in the `kms_s3` key policy — a change that must be made in the **security** module. Falls back to SSE-AES256 (still encrypted at rest).
- **VPC Flow Logs capture ALL traffic:** `traffic_type = "ALL"` captures both accepted and rejected flows. Use CloudWatch Insights to query rejected traffic for security investigation.
- **`treat_missing_data = "notBreaching"` on all alarms:** Prevents false positive alerts during Lambda cold starts, service warm-up, or when metrics are not yet emitted (e.g. no SQS messages = no visible DLQ depth metric).
- **DynamoDB alarms use `for_each`:** A single alarm definition iterates over the `dynamodb_table_names` list to produce one `SystemErrors` alarm per table. Table names are passed as static strings derived from input variables only (not module outputs) so `for_each` keys are always resolvable during `terraform import`.
- **Lambda duration alarm uses p99:** Extended statistic `p99` catches outlier slow invocations approaching the 30-second timeout. Average duration would mask tail latency spikes.
- **SNS email subscription:** After first apply, manually confirm the subscription email sent by AWS SNS. Alarms fire to the SNS topic immediately; email delivery requires confirmation.
- **`alb_arn_suffix` not full ARN:** CloudWatch metrics use the ALB ARN suffix (e.g. `app/name/abc123`) as a dimension, not the full ARN. The compute module exports `alb_arn_suffix` specifically for this purpose.

---

## Cross-Module Dependency Graph

```
vpc-networking ──────────────────────────────────► security
     │                                                 │
     │                                                 │
     ▼                                                 ▼
   compute ◄────── auth ◄──────────────────── serverless ◄─── data-layer ◄─┐
     │                │                           │                          │
     │                └──────────► security ──────┘                         │
     │                                                                       │
     └──────────────► cdn                          storage ──────────────────┘
                                                      │
                                                  sftp-pipeline
```

**Tabular view:**

| Module | Direct Dependencies | Output Consumers |
|---|---|---|
| `vpc-networking` | none | `security`, `data-layer`, `compute`, `monitoring` |
| `auth` | none | `security`, `serverless`, `compute` |
| `security` | `vpc-networking`, `auth` | `data-layer`, `storage`, `serverless`, `sftp-pipeline`, `compute`, `monitoring` |
| `data-layer` | `vpc-networking`, `security` | `serverless`, `compute`, `monitoring` |
| `storage` | `security` | `serverless`, `sftp-pipeline`, `compute`, `cdn` |
| `serverless` | `security`, `data-layer`, `storage`, `auth` | `compute`, `monitoring` |
| `sftp-pipeline` | `storage`, `security` | *(terminal)* |
| `compute` | `vpc-networking`, `security`, `data-layer`, `auth`, `serverless`, `storage` | `cdn`, `monitoring` |
| `cdn` | `storage`, `compute` | *(terminal)* |
| `monitoring` | `vpc-networking`, `security`, `compute`, `data-layer`, `serverless` | *(terminal)* |

---

## Common Variables

These variables are required by most or all modules. Define them once in `terraform.tfvars` or `environments/dev/terraform.tfvars`:

| Variable | Type | Default | Description |
|---|---|---|---|
| `aws_region` | `string` | `ap-southeast-1` | AWS region for all resources |
| `environment` | `string` | `dev` | Environment name (`dev` or `prod`) |
| `project_name` | `string` | `itsa-testing-setup` | Prefix for all resource names |
| `availability_zones` | `list(string)` | `["ap-southeast-1a", "ap-southeast-1b"]` | Two AZs for multi-AZ resources |
| `vpc_cidr` | `string` | `10.0.0.0/16` | VPC CIDR block |
| `cost_center` | `string` | `CS301` | Cost allocation tag |
| `created_date` | `string` | `2026-02-21` | Project creation date tag |

---

## Getting Started

### Prerequisites

- Terraform >= 1.7
- AWS CLI configured with profile `itsa-g1t2` (or override `var.profile`)
- Remote state bucket and DynamoDB lock table already bootstrapped (see root `CLAUDE.md` for bootstrap commands)

### Workflow

```bash
# 1. Initialize — download providers, configure remote state
terraform init

# 2. Validate — check syntax and configuration
terraform validate

# 3. Format — normalize all .tf files
terraform fmt -recursive

# 4. Plan — preview changes
terraform plan -out=tfplan -var-file="environments/dev/terraform.tfvars"

# 5. Apply — create or update infrastructure
terraform apply tfplan

# 6. Destroy — tear down (use with caution)
terraform destroy -var-file="environments/dev/terraform.tfvars"
```

### Required `terraform.tfvars` Keys

The following variables have no defaults and **must** be set in your `terraform.tfvars`:

```hcl
# Auth
callback_urls         = ["http://localhost:3000/callback"]
logout_urls           = ["http://localhost:3000"]
ses_sender_email      = "no-reply@example.com"

# SFTP Pipeline
sftp_user_ssh_public_key = "ssh-rsa AAAA..."

# Optional — omit to use CloudFront default certificate
# domain_name           = "crm.example.com"
# route53_zone_name     = "example.com"
# alarm_email           = "ops@example.com"
```

### Post-Apply Manual Steps

1. **SES verification:** Check the inbox of `ses_sender_email` and click the verification link. Lambda functions cannot send email until this is complete.
2. **SNS alarm subscription:** If `alarm_email` is set, confirm the subscription email from AWS SNS.
3. **SFTP public key:** Provide the private key counterpart to the external system connecting to the Transfer Family endpoint (`module.sftp_pipeline.transfer_server_endpoint`).
4. **Container images:** Push real images to the ECR repositories (`module.compute.ecr_repo_account_service_url`, `module.compute.ecr_repo_client_service_url`) and update `container_image_account` / `container_image_client` in `terraform.tfvars`.

---

## Dev Runtime Commands (PowerShell)

These commands match the current `environments/dev/dev.tfvars` values:
- Region: `ap-southeast-1`
- Profile: `itsa-g1t2`
- ECS Cluster: `itsa-testing-setup-dev-ecs-cluster`
- Aurora Cluster Identifier: `itsa-testing-setup-dev-aurora`

### Start Aurora (RDS Cluster)

```powershell
aws rds start-db-cluster `
  --db-cluster-identifier itsa-testing-setup-dev-aurora `
  --region ap-southeast-1 --profile itsa-g1t2 --no-cli-pager
```

### Wait Until Aurora Is Available (Optional)

Use this after `start-db-cluster` if you want to block until DB is ready.

```powershell
aws rds wait db-cluster-available `
  --db-cluster-identifier itsa-testing-setup-dev-aurora `
  --region ap-southeast-1 --profile itsa-g1t2
```

### Stop Aurora (RDS Cluster)

```powershell
aws rds stop-db-cluster `
  --db-cluster-identifier itsa-testing-setup-dev-aurora `
  --region ap-southeast-1 --profile itsa-g1t2 --no-cli-pager
```

### Start All Non-Lambda ECS Services (Scale to 1)

```powershell
$services = @("account-primary","account-secondary","client-primary","client-secondary")
foreach ($svc in $services) {
  aws ecs update-service `
    --cluster itsa-testing-setup-dev-ecs-cluster `
    --service "itsa-testing-setup-dev-$svc" `
    --desired-count 1 `
    --region ap-southeast-1 --profile itsa-g1t2 --no-cli-pager
}
```

### Stop All Non-Lambda ECS Services (Scale to 0)

```powershell
$services = @("account-primary","account-secondary","client-primary","client-secondary")
foreach ($svc in $services) {
  aws ecs update-service `
    --cluster itsa-testing-setup-dev-ecs-cluster `
    --service "itsa-testing-setup-dev-$svc" `
    --desired-count 0 `
    --region ap-southeast-1 --profile itsa-g1t2 --no-cli-pager
}
```

### Start/Stop a Single ECS Service Example (`account-primary`)

```powershell
# Start
aws ecs update-service `
  --cluster itsa-testing-setup-dev-ecs-cluster `
  --service itsa-testing-setup-dev-account-primary `
  --desired-count 1 `
  --region ap-southeast-1 --profile itsa-g1t2 --no-cli-pager

# Stop
aws ecs update-service `
  --cluster itsa-testing-setup-dev-ecs-cluster `
  --service itsa-testing-setup-dev-account-primary `
  --desired-count 0 `
  --region ap-southeast-1 --profile itsa-g1t2 --no-cli-pager
```

### Check ECS Desired vs Running Counts

```powershell
aws ecs describe-services `
  --cluster itsa-testing-setup-dev-ecs-cluster `
  --services "itsa-testing-setup-dev-account-primary" "itsa-testing-setup-dev-account-secondary" "itsa-testing-setup-dev-client-primary" "itsa-testing-setup-dev-client-secondary" `
  --query "services[].{service:serviceName,desired:desiredCount,running:runningCount,status:status}" `
  --output table `
  --region ap-southeast-1 --profile itsa-g1t2
```
