# =============================================================================
# Security Module
#
# Contains: Security groups, KMS keys, IAM roles & policies, VPC endpoint
# SG associations. All security concerns consolidated in one module.
#
# Source files: security_groups.tf, kms.tf, iam.tf, ECR endpoint SG from
# vpc_endpoints.tf, plus 3 aws_vpc_endpoint_security_group_association
# resources that attach SGs to VPC endpoints created in vpc-networking.
# =============================================================================


# =============================================================================
# Module-Level Locals
#
# Recomputed from project_name + environment (same formulas as root locals.tf).
# Modules do not inherit root locals  -  must be defined locally.
# =============================================================================


locals {
  # DynamoDB table names
  dynamodb_table_accounts_name           = "${var.project_name}-${var.environment}-table-accounts"
  dynamodb_table_logs_name               = "${var.project_name}-${var.environment}-table-logs"
  dynamodb_table_users_name              = "${var.project_name}-${var.environment}-table-users"
  dynamodb_table_transactions_name       = "${var.project_name}-${var.environment}-table-transactions"
  dynamodb_table_transaction_outbox_name = "${var.project_name}-${var.environment}-table-transaction-outbox"

  # SQS queue names
  sqs_queue_logging_name                = "${var.project_name}-${var.environment}-queue-logging"
  sqs_queue_fraud_notification_name     = "${var.project_name}-${var.environment}-queue-fraud-notification"
  sqs_queue_fraud_permanent_errors_name = "${var.project_name}-${var.environment}-queue-fraud-notification-permanent-errors"
  sqs_queue_email_notifications_name    = "${var.project_name}-${var.environment}-queue-email-notifications"
  sqs_queue_reassignment_name           = "${var.project_name}-${var.environment}-queue-client-agent-reassignment"

  # CloudWatch log group names  -  Lambda (email)
  log_group_lambda_email = "/aws/lambda/${var.project_name}-${var.environment}-email"

  # S3 bucket names
  s3_bucket_sftp_name = "${var.project_name}-${var.environment}-bucket-sftp"

  # ECR repository names
  ecr_repo_account_service_name = "${var.project_name}-${var.environment}-account-service"
  ecr_repo_client_service_name  = "${var.project_name}-${var.environment}-client-service"
  ecr_repo_k6_name              = "${var.project_name}-${var.environment}-k6"

  # Secrets Manager path prefixes
  secrets_prefix_account = "${var.project_name}/${var.environment}/account-service"
  secrets_prefix_client  = "${var.project_name}/${var.environment}/client-service"
  secrets_prefix_sftp    = "${var.project_name}/${var.environment}/sftp"

  # CloudWatch log group names  -  ECS
  log_group_ecs_account = "/ecs/${var.project_name}-${var.environment}-account-service"
  log_group_ecs_client  = "/ecs/${var.project_name}-${var.environment}-client-service"
  log_group_ecs_k6      = "/ecs/${var.project_name}-${var.environment}-k6"

  # CloudWatch log group names  -  Lambda
  log_group_lambda_logging      = "/aws/lambda/${var.project_name}-${var.environment}-logging"
  log_group_lambda_user         = "/aws/lambda/${var.project_name}-${var.environment}-user"
  log_group_lambda_sftp_fetch   = "/aws/lambda/${var.project_name}-${var.environment}-sftp-fetch"
  log_group_lambda_s3_ingest    = "/aws/lambda/${var.project_name}-${var.environment}-s3-ingest"
  log_group_lambda_anomaly      = "/aws/lambda/${var.project_name}-${var.environment}-anomaly-detection"
  log_group_lambda_notification = "/aws/lambda/${var.project_name}-${var.environment}-notification"
}

locals {
  # ARNs constructed locally using naming convention  -  avoids circular dependency
  # (security module is at position 3; data-layer at position 4; security cannot
  # depend on data-layer outputs)
  dynamodb_table_logs_arn = "arn:aws:dynamodb:${var.aws_region}:${data.aws_caller_identity.current.account_id}:table/${local.dynamodb_table_logs_name}"
}

locals {
  log_group_lambda_fraud_ai_explainer = "/aws/lambda/${var.project_name}-${var.environment}-fraud-ai-explainer"
}


# =============================================================================
# Data Sources
# =============================================================================

# Used for ARN construction throughout this module (KMS key policies + IAM policies).
data "aws_caller_identity" "current" {}

# CloudFront managed prefix list  -  restricts ALB ingress to CloudFront edge nodes only.
data "aws_ec2_managed_prefix_list" "cloudfront" {
  name = "com.amazonaws.global.cloudfront.origin-facing"
}


# =============================================================================
# Security Groups  -  Phase 3
#
# Protects all in-VPC resources: ALB, ECS (Account & Client services),
# RDS Aurora, ElastiCache Redis, and VPC endpoint ENIs.
# =============================================================================

# =============================================================================
# 1. ALB Security Group
# =============================================================================
resource "aws_security_group" "alb" {
  name        = "${var.project_name}-${var.environment}-sg-alb"
  description = "ALB: accept HTTPS from CloudFront prefix list; egress to ECS tasks on app_port"
  vpc_id      = var.vpc_id

  tags = {
    Name      = "${var.project_name}-${var.environment}-sg-alb"
    Component = "alb"
  }
}

resource "aws_security_group_rule" "alb_egress_ecs_account_primary" {
  type                     = "egress"
  from_port                = var.app_port
  to_port                  = var.app_port
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.ecs_account_primary.id
  security_group_id        = aws_security_group.alb.id
  description              = "Forward requests to Account Service primary tasks in AZ-1a"
}

resource "aws_security_group_rule" "alb_egress_ecs_account_secondary" {
  type                     = "egress"
  from_port                = var.app_port
  to_port                  = var.app_port
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.ecs_account_secondary.id
  security_group_id        = aws_security_group.alb.id
  description              = "Forward requests to Account Service secondary tasks in AZ-1b"
}

resource "aws_security_group_rule" "alb_egress_ecs_client_primary" {
  type                     = "egress"
  from_port                = var.app_port
  to_port                  = var.app_port
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.ecs_client_primary.id
  security_group_id        = aws_security_group.alb.id
  description              = "Forward requests to Client Service primary tasks in AZ-1a"
}

resource "aws_security_group_rule" "alb_egress_ecs_client_secondary" {
  type                     = "egress"
  from_port                = var.app_port
  to_port                  = var.app_port
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.ecs_client_secondary.id
  security_group_id        = aws_security_group.alb.id
  description              = "Forward requests to Client Service secondary tasks in AZ-1b"
}

# Web ingress (HTTP + HTTPS) restricted to CloudFront edge nodes only - prevents WAF bypass via
# direct ALB DNS access. A single rule covering ports 80-443 is used intentionally:
# AWS counts each entry in a managed prefix list against the SG inbound rule limit (60 default).
# The CloudFront prefix list (pl-31a34658) has 45 entries; two separate rules (port 80 + port 443)
# would consume 45+45=90 slots, exceeding the limit. One rule with from_port=80/to_port=443
# uses 45 slots. Ports 81-442 are technically open from CloudFront IPs but the ALB only
# listens on 80 and 443, so no traffic reaches those intermediate ports in practice.
resource "aws_security_group_rule" "alb_ingress_http_cloudfront" {
  type              = "ingress"
  from_port         = 80
  to_port           = 443
  protocol          = "tcp"
  prefix_list_ids   = [data.aws_ec2_managed_prefix_list.cloudfront.id]
  security_group_id = aws_security_group.alb.id
  description       = "HTTP(80) and HTTPS(443) from CloudFront edge nodes only - WAF bypass prevention"
}

# =============================================================================
# k6 Load-Test ECS Task Security Group
#
# Dedicated SG for the k6 Fargate task that runs inside the VPC.
# Egress to the ALB on 443 (VPC-internal — source SG, not CIDR) and to the
# internet on 443 so k6 can reach the Cognito API for token pre-fetching.
# The ALB ingress rule below allows this SG as a source, keeping the ALB
# closed to the public internet while permitting VPC-internal k6 traffic.
# =============================================================================

resource "aws_security_group" "ecs_k6" {
  name        = "${var.project_name}-${var.environment}-sg-ecs-k6"
  description = "k6 load-test ECS task: HTTPS egress to ALB (VPC-internal) and Cognito (internet)"
  vpc_id      = var.vpc_id

  tags = {
    Name      = "${var.project_name}-${var.environment}-sg-ecs-k6"
    Component = "k6"
  }
}

# k6 → ALB HTTPS (VPC-internal, source SG)
resource "aws_security_group_rule" "ecs_k6_egress_alb" {
  type                     = "egress"
  from_port                = 443
  to_port                  = 443
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.alb.id
  security_group_id        = aws_security_group.ecs_k6.id
  description              = "k6 ECS task to ALB HTTPS (VPC-internal)"
}

# k6 → internet HTTPS — required for Cognito InitiateAuth in setup()
resource "aws_security_group_rule" "ecs_k6_egress_https_internet" {
  type              = "egress"
  from_port         = 443
  to_port           = 443
  protocol          = "tcp"
  cidr_blocks       = ["0.0.0.0/0"]
  security_group_id = aws_security_group.ecs_k6.id
  description       = "k6 ECS task to internet HTTPS (Cognito auth)"
}

# ALB accepts HTTPS from k6 ECS task SG (VPC-internal only — does not open ALB to internet)
resource "aws_security_group_rule" "alb_ingress_k6_ecs" {
  type                     = "ingress"
  from_port                = 443
  to_port                  = 443
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.ecs_k6.id
  security_group_id        = aws_security_group.alb.id
  description              = "ALB accepts HTTPS from k6 ECS task (VPC-internal)"
}

# =============================================================================
# 2. ECS Account Service - Primary (private-app-1, ap-southeast-1a)
# =============================================================================
resource "aws_security_group" "ecs_account_primary" {
  name        = "${var.project_name}-${var.environment}-sg-ecs-account-primary"
  description = "ECS Account Service primary (AZ-1a): ALB ingress; ElastiCache/Secrets/NAT egress"
  vpc_id      = var.vpc_id

  tags = {
    Name      = "${var.project_name}-${var.environment}-sg-ecs-account-primary"
    Component = "ecs-account-primary"
  }
}

resource "aws_security_group_rule" "ecs_account_primary_ingress_alb" {
  type                     = "ingress"
  from_port                = var.app_port
  to_port                  = var.app_port
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.alb.id
  security_group_id        = aws_security_group.ecs_account_primary.id
  description              = "Receive application traffic from ALB only"
}

resource "aws_security_group_rule" "ecs_account_primary_egress_elasticache" {
  type                     = "egress"
  from_port                = 6379
  to_port                  = 6379
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.elasticache_account.id
  security_group_id        = aws_security_group.ecs_account_primary.id
  description              = "Account Service cache reads/writes - ElastiCache Account cluster"
}

resource "aws_security_group_rule" "ecs_account_primary_egress_secretsmanager" {
  type                     = "egress"
  from_port                = 443
  to_port                  = 443
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.secretsmanager_endpoint.id
  security_group_id        = aws_security_group.ecs_account_primary.id
  description              = "Retrieve secrets via Secrets Manager PrivateLink (no internet exposure)"
}

resource "aws_security_group_rule" "ecs_account_primary_egress_nat" {
  type              = "egress"
  from_port         = 443
  to_port           = 443
  protocol          = "tcp"
  cidr_blocks       = ["0.0.0.0/0"]
  security_group_id = aws_security_group.ecs_account_primary.id
  description       = "DynamoDB, SQS, Cognito, CloudWatch route via NAT Gateway by architecture decision - VPC endpoints deliberately absent for these services"
}

# =============================================================================
# 3. ECS Account Service - Secondary (private-app-2, ap-southeast-1b)
# =============================================================================
resource "aws_security_group" "ecs_account_secondary" {
  name        = "${var.project_name}-${var.environment}-sg-ecs-account-secondary"
  description = "ECS Account Service secondary (AZ-1b): ALB ingress; ElastiCache/Secrets/NAT egress"
  vpc_id      = var.vpc_id

  tags = {
    Name      = "${var.project_name}-${var.environment}-sg-ecs-account-secondary"
    Component = "ecs-account-secondary"
  }
}

resource "aws_security_group_rule" "ecs_account_secondary_ingress_alb" {
  type                     = "ingress"
  from_port                = var.app_port
  to_port                  = var.app_port
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.alb.id
  security_group_id        = aws_security_group.ecs_account_secondary.id
  description              = "Receive application traffic from ALB only"
}

resource "aws_security_group_rule" "ecs_account_secondary_egress_elasticache" {
  type                     = "egress"
  from_port                = 6379
  to_port                  = 6379
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.elasticache_account.id
  security_group_id        = aws_security_group.ecs_account_secondary.id
  description              = "Account Service cache reads/writes - ElastiCache Account cluster"
}

resource "aws_security_group_rule" "ecs_account_secondary_egress_secretsmanager" {
  type                     = "egress"
  from_port                = 443
  to_port                  = 443
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.secretsmanager_endpoint.id
  security_group_id        = aws_security_group.ecs_account_secondary.id
  description              = "Retrieve secrets via Secrets Manager PrivateLink (no internet exposure)"
}

resource "aws_security_group_rule" "ecs_account_secondary_egress_nat" {
  type              = "egress"
  from_port         = 443
  to_port           = 443
  protocol          = "tcp"
  cidr_blocks       = ["0.0.0.0/0"]
  security_group_id = aws_security_group.ecs_account_secondary.id
  description       = "DynamoDB, SQS, Cognito, CloudWatch route via NAT Gateway by architecture decision - VPC endpoints deliberately absent for these services"
}

# =============================================================================
# 4. ECS Client Service - Primary (private-app-1, ap-southeast-1a)
# =============================================================================
resource "aws_security_group" "ecs_client_primary" {
  name        = "${var.project_name}-${var.environment}-sg-ecs-client-primary"
  description = "ECS Client Service primary (AZ-1a): ALB ingress; RDS/ElastiCache/Secrets/NAT egress"
  vpc_id      = var.vpc_id

  tags = {
    Name      = "${var.project_name}-${var.environment}-sg-ecs-client-primary"
    Component = "ecs-client-primary"
  }
}

resource "aws_security_group_rule" "ecs_client_primary_ingress_alb" {
  type                     = "ingress"
  from_port                = var.app_port
  to_port                  = var.app_port
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.alb.id
  security_group_id        = aws_security_group.ecs_client_primary.id
  description              = "Receive application traffic from ALB only"
}

resource "aws_security_group_rule" "ecs_client_primary_egress_rds_primary" {
  type                     = "egress"
  from_port                = 5432
  to_port                  = 5432
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.rds_primary.id
  security_group_id        = aws_security_group.ecs_client_primary.id
  description              = "PostgreSQL write queries to Aurora RDS primary writer node"
}

resource "aws_security_group_rule" "ecs_client_primary_egress_elasticache" {
  type                     = "egress"
  from_port                = 6379
  to_port                  = 6379
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.elasticache_client.id
  security_group_id        = aws_security_group.ecs_client_primary.id
  description              = "Client Service cache reads/writes - ElastiCache Client cluster"
}

resource "aws_security_group_rule" "ecs_client_primary_egress_secretsmanager" {
  type                     = "egress"
  from_port                = 443
  to_port                  = 443
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.secretsmanager_endpoint.id
  security_group_id        = aws_security_group.ecs_client_primary.id
  description              = "Retrieve secrets via Secrets Manager PrivateLink (no internet exposure)"
}

resource "aws_security_group_rule" "ecs_client_primary_egress_nat" {
  type              = "egress"
  from_port         = 443
  to_port           = 443
  protocol          = "tcp"
  cidr_blocks       = ["0.0.0.0/0"]
  security_group_id = aws_security_group.ecs_client_primary.id
  description       = "SQS, Cognito, CloudWatch route via NAT Gateway by architecture decision - VPC endpoints deliberately absent for these services"
}

# =============================================================================
# 5. ECS Client Service - Secondary (private-app-2, ap-southeast-1b)
# =============================================================================
resource "aws_security_group" "ecs_client_secondary" {
  name        = "${var.project_name}-${var.environment}-sg-ecs-client-secondary"
  description = "ECS Client Service secondary (AZ-1b): ALB ingress; RDS/ElastiCache/Secrets/NAT egress"
  vpc_id      = var.vpc_id

  tags = {
    Name      = "${var.project_name}-${var.environment}-sg-ecs-client-secondary"
    Component = "ecs-client-secondary"
  }
}

resource "aws_security_group_rule" "ecs_client_secondary_ingress_alb" {
  type                     = "ingress"
  from_port                = var.app_port
  to_port                  = var.app_port
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.alb.id
  security_group_id        = aws_security_group.ecs_client_secondary.id
  description              = "Receive application traffic from ALB only"
}


resource "aws_security_group_rule" "ecs_client_secondary_egress_rds_primary" {
  type                     = "egress"
  from_port                = 5432
  to_port                  = 5432
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.rds_primary.id
  security_group_id        = aws_security_group.ecs_client_secondary.id
  description              = "PostgreSQL write queries to Aurora RDS primary writer node"
}

resource "aws_security_group_rule" "ecs_client_secondary_egress_elasticache" {
  type                     = "egress"
  from_port                = 6379
  to_port                  = 6379
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.elasticache_client.id
  security_group_id        = aws_security_group.ecs_client_secondary.id
  description              = "Client Service cache reads/writes - ElastiCache Client cluster"
}

resource "aws_security_group_rule" "ecs_client_secondary_egress_secretsmanager" {
  type                     = "egress"
  from_port                = 443
  to_port                  = 443
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.secretsmanager_endpoint.id
  security_group_id        = aws_security_group.ecs_client_secondary.id
  description              = "Retrieve secrets via Secrets Manager PrivateLink (no internet exposure)"
}

resource "aws_security_group_rule" "ecs_client_secondary_egress_nat" {
  type              = "egress"
  from_port         = 443
  to_port           = 443
  protocol          = "tcp"
  cidr_blocks       = ["0.0.0.0/0"]
  security_group_id = aws_security_group.ecs_client_secondary.id
  description       = "SQS, Cognito, CloudWatch route via NAT Gateway by architecture decision - VPC endpoints deliberately absent for these services"
}

# =============================================================================
# 6. RDS Security Group (private-db-1 and private-db-2)
# =============================================================================
resource "aws_security_group" "rds_primary" {
  name        = "${var.project_name}-${var.environment}-sg-rds-primary"
  description = "RDS Aurora writer and reader (single SG  -  failover safe): PostgreSQL from Client Service only; no egress"
  vpc_id      = var.vpc_id

  tags = {
    Name      = "${var.project_name}-${var.environment}-sg-rds-primary"
    Component = "rds-primary"
  }
}

resource "aws_security_group_rule" "rds_primary_ingress_ecs_client_primary" {
  type                     = "ingress"
  from_port                = 5432
  to_port                  = 5432
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.ecs_client_primary.id
  security_group_id        = aws_security_group.rds_primary.id
  description              = "Client Service primary tasks - read/write client profile records (AZ-1a)"
}

resource "aws_security_group_rule" "rds_primary_ingress_ecs_client_secondary" {
  type                     = "ingress"
  from_port                = 5432
  to_port                  = 5432
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.ecs_client_secondary.id
  security_group_id        = aws_security_group.rds_primary.id
  description              = "Client Service secondary tasks - read/write client profile records (AZ-1b)"
}

# =============================================================================
# 7. ElastiCache Account Security Group
# =============================================================================
resource "aws_security_group" "elasticache_account" {
  name        = "${var.project_name}-${var.environment}-sg-elasticache-account"
  description = "ElastiCache Redis for Account Service: Redis from Account ECS tasks only; no egress"
  vpc_id      = var.vpc_id

  tags = {
    Name      = "${var.project_name}-${var.environment}-sg-elasticache-account"
    Component = "elasticache-account"
  }
}

resource "aws_security_group_rule" "elasticache_account_ingress_ecs_account_primary" {
  type                     = "ingress"
  from_port                = 6379
  to_port                  = 6379
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.ecs_account_primary.id
  security_group_id        = aws_security_group.elasticache_account.id
  description              = "Account Service primary tasks - cache reads and writes (AZ-1a)"
}

resource "aws_security_group_rule" "elasticache_account_ingress_ecs_account_secondary" {
  type                     = "ingress"
  from_port                = 6379
  to_port                  = 6379
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.ecs_account_secondary.id
  security_group_id        = aws_security_group.elasticache_account.id
  description              = "Account Service secondary tasks - cache reads and writes (AZ-1b)"
}

# =============================================================================
# 8. ElastiCache Client Security Group
# =============================================================================
resource "aws_security_group" "elasticache_client" {
  name        = "${var.project_name}-${var.environment}-sg-elasticache-client"
  description = "ElastiCache Redis for Client Service: Redis from Client ECS tasks only; no egress"
  vpc_id      = var.vpc_id

  tags = {
    Name      = "${var.project_name}-${var.environment}-sg-elasticache-client"
    Component = "elasticache-client"
  }
}

resource "aws_security_group_rule" "elasticache_client_ingress_ecs_client_primary" {
  type                     = "ingress"
  from_port                = 6379
  to_port                  = 6379
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.ecs_client_primary.id
  security_group_id        = aws_security_group.elasticache_client.id
  description              = "Client Service primary tasks - cache reads and writes (AZ-1a)"
}

resource "aws_security_group_rule" "elasticache_client_ingress_ecs_client_secondary" {
  type                     = "ingress"
  from_port                = 6379
  to_port                  = 6379
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.ecs_client_secondary.id
  security_group_id        = aws_security_group.elasticache_client.id
  description              = "Client Service secondary tasks - cache reads and writes (AZ-1b)"
}

# =============================================================================
# 9. Secrets Manager VPC Endpoint Security Group
# =============================================================================
resource "aws_security_group" "secretsmanager_endpoint" {
  name        = "${var.project_name}-${var.environment}-sg-secretsmanager-endpoint"
  description = "Secrets Manager PrivateLink endpoint ENI: HTTPS from ECS tasks only; no egress"
  vpc_id      = var.vpc_id

  tags = {
    Name      = "${var.project_name}-${var.environment}-sg-secretsmanager-endpoint"
    Component = "secretsmanager-endpoint"
  }
}

resource "aws_security_group_rule" "secretsmanager_endpoint_ingress_ecs_account_primary" {
  type                     = "ingress"
  from_port                = 443
  to_port                  = 443
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.ecs_account_primary.id
  security_group_id        = aws_security_group.secretsmanager_endpoint.id
  description              = "Account Service primary tasks fetch credentials via PrivateLink (AZ-1a)"
}

resource "aws_security_group_rule" "secretsmanager_endpoint_ingress_ecs_account_secondary" {
  type                     = "ingress"
  from_port                = 443
  to_port                  = 443
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.ecs_account_secondary.id
  security_group_id        = aws_security_group.secretsmanager_endpoint.id
  description              = "Account Service secondary tasks fetch credentials via PrivateLink (AZ-1b)"
}

resource "aws_security_group_rule" "secretsmanager_endpoint_ingress_ecs_client_primary" {
  type                     = "ingress"
  from_port                = 443
  to_port                  = 443
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.ecs_client_primary.id
  security_group_id        = aws_security_group.secretsmanager_endpoint.id
  description              = "Client Service primary tasks fetch credentials via PrivateLink (AZ-1a)"
}

resource "aws_security_group_rule" "secretsmanager_endpoint_ingress_ecs_client_secondary" {
  type                     = "ingress"
  from_port                = 443
  to_port                  = 443
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.ecs_client_secondary.id
  security_group_id        = aws_security_group.secretsmanager_endpoint.id
  description              = "Client Service secondary tasks fetch credentials via PrivateLink (AZ-1b)"
}

# =============================================================================
# 10. ECR Endpoint Security Group
# =============================================================================
resource "aws_security_group" "ecr_endpoint" {
  name        = "${var.project_name}-${var.environment}-sg-ecr-endpoint"
  description = "ECR PrivateLink endpoint ENI: HTTPS from ECS tasks only; no egress"
  vpc_id      = var.vpc_id

  tags = {
    Name      = "${var.project_name}-${var.environment}-sg-ecr-endpoint"
    Component = "ecr-endpoint"
  }
}

# ECR endpoint ingress rules (from each ECS task SG)
resource "aws_security_group_rule" "ecr_endpoint_ingress_ecs_account_primary" {
  type                     = "ingress"
  from_port                = 443
  to_port                  = 443
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.ecs_account_primary.id
  security_group_id        = aws_security_group.ecr_endpoint.id
  description              = "Account Service primary tasks pull container image from ECR (AZ-1a)"
}

resource "aws_security_group_rule" "ecr_endpoint_ingress_ecs_account_secondary" {
  type                     = "ingress"
  from_port                = 443
  to_port                  = 443
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.ecs_account_secondary.id
  security_group_id        = aws_security_group.ecr_endpoint.id
  description              = "Account Service secondary tasks pull container image from ECR (AZ-1b)"
}

resource "aws_security_group_rule" "ecr_endpoint_ingress_ecs_client_primary" {
  type                     = "ingress"
  from_port                = 443
  to_port                  = 443
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.ecs_client_primary.id
  security_group_id        = aws_security_group.ecr_endpoint.id
  description              = "Client Service primary tasks pull container image from ECR (AZ-1a)"
}

resource "aws_security_group_rule" "ecr_endpoint_ingress_ecs_client_secondary" {
  type                     = "ingress"
  from_port                = 443
  to_port                  = 443
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.ecs_client_secondary.id
  security_group_id        = aws_security_group.ecr_endpoint.id
  description              = "Client Service secondary tasks pull container image from ECR (AZ-1b)"
}

# ECS egress rules to ECR endpoint
resource "aws_security_group_rule" "ecs_account_primary_egress_ecr" {
  type                     = "egress"
  from_port                = 443
  to_port                  = 443
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.ecr_endpoint.id
  security_group_id        = aws_security_group.ecs_account_primary.id
  description              = "ECR image pulls via PrivateLink (ecr.dkr and ecr.api endpoints)"
}

resource "aws_security_group_rule" "ecs_account_secondary_egress_ecr" {
  type                     = "egress"
  from_port                = 443
  to_port                  = 443
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.ecr_endpoint.id
  security_group_id        = aws_security_group.ecs_account_secondary.id
  description              = "ECR image pulls via PrivateLink (ecr.dkr and ecr.api endpoints)"
}

resource "aws_security_group_rule" "ecs_client_primary_egress_ecr" {
  type                     = "egress"
  from_port                = 443
  to_port                  = 443
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.ecr_endpoint.id
  security_group_id        = aws_security_group.ecs_client_primary.id
  description              = "ECR image pulls via PrivateLink (ecr.dkr and ecr.api endpoints)"
}

resource "aws_security_group_rule" "ecs_client_secondary_egress_ecr" {
  type                     = "egress"
  from_port                = 443
  to_port                  = 443
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.ecr_endpoint.id
  security_group_id        = aws_security_group.ecs_client_secondary.id
  description              = "ECR image pulls via PrivateLink (ecr.dkr and ecr.api endpoints)"
}

resource "aws_security_group_rule" "ecr_endpoint_ingress_k6" {
  type                     = "ingress"
  from_port                = 443
  to_port                  = 443
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.ecs_k6.id
  security_group_id        = aws_security_group.ecr_endpoint.id
  description              = "k6 ECS task pulls container image from ECR via PrivateLink"
}

resource "aws_security_group_rule" "ecs_k6_egress_ecr" {
  type                     = "egress"
  from_port                = 443
  to_port                  = 443
  protocol                 = "tcp"
  source_security_group_id = aws_security_group.ecr_endpoint.id
  security_group_id        = aws_security_group.ecs_k6.id
  description              = "k6 ECS task to ECR endpoint via PrivateLink"
}

# ALB accepts HTTPS from NAT gateway EIPs (k6 task traffic exits VPC via NAT before hitting ALB public IP)
resource "aws_security_group_rule" "alb_ingress_nat_gw_k6" {
  type              = "ingress"
  from_port         = 443
  to_port           = 443
  protocol          = "tcp"
  cidr_blocks       = ["122.248.255.146/32", "54.255.190.17/32"]
  security_group_id = aws_security_group.alb.id
  description       = "ALB accepts HTTPS from NAT gateway EIPs (k6 load test egress)"
}



# =============================================================================
# VPC Endpoint Security Group Associations
#
# These associate security groups (defined above) with VPC endpoints (created
# in the vpc-networking module). This pattern breaks the circular dependency:
# vpc-networking creates endpoints without SGs, security module attaches SGs.
# Reference: hashicorp/aws provider aws_vpc_endpoint_security_group_association
# =============================================================================

resource "aws_vpc_endpoint_security_group_association" "secretsmanager" {
  vpc_endpoint_id   = var.secretsmanager_endpoint_id
  security_group_id = aws_security_group.secretsmanager_endpoint.id
}

resource "aws_vpc_endpoint_security_group_association" "ecr_dkr" {
  vpc_endpoint_id   = var.ecr_dkr_endpoint_id
  security_group_id = aws_security_group.ecr_endpoint.id
}

resource "aws_vpc_endpoint_security_group_association" "ecr_api" {
  vpc_endpoint_id   = var.ecr_api_endpoint_id
  security_group_id = aws_security_group.ecr_endpoint.id
}


# =============================================================================
# KMS Customer-Managed Keys  -  Phase 5
# =============================================================================

resource "aws_kms_key" "rds" {
  description             = "Customer-managed KMS key for Aurora RDS storage encryption and Performance Insights"
  enable_key_rotation     = true
  deletion_window_in_days = 30

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid    = "RootAccountAdmin"
        Effect = "Allow"
        Principal = {
          AWS = "arn:aws:iam::${data.aws_caller_identity.current.account_id}:root"
        }
        Action   = "kms:*"
        Resource = "*"
      },
      {
        Sid    = "RDSServiceEncryption"
        Effect = "Allow"
        Principal = {
          Service = "rds.amazonaws.com"
        }
        Action = [
          "kms:GenerateDataKey*",
          "kms:Decrypt",
          "kms:DescribeKey",
          "kms:CreateGrant",
        ]
        Resource = "*"
      },
    ]
  })

  tags = {
    Name      = "${var.project_name}-${var.environment}-kms-rds"
    Component = "kms-rds"
  }
}

resource "aws_kms_alias" "rds" {
  name          = "alias/${var.project_name}-${var.environment}-rds"
  target_key_id = aws_kms_key.rds.key_id
}

resource "aws_kms_key" "dynamodb" {
  description             = "Customer-managed KMS key for DynamoDB table encryption (Accounts, Logs, Users, Transactions)"
  enable_key_rotation     = true
  deletion_window_in_days = 30

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid    = "RootAccountAdmin"
        Effect = "Allow"
        Principal = {
          AWS = "arn:aws:iam::${data.aws_caller_identity.current.account_id}:root"
        }
        Action   = "kms:*"
        Resource = "*"
      },
      {
        Sid    = "DynamoDBServiceEncryption"
        Effect = "Allow"
        Principal = {
          Service = "dynamodb.amazonaws.com"
        }
        Action = [
          "kms:GenerateDataKey*",
          "kms:Decrypt",
          "kms:DescribeKey",
          "kms:CreateGrant",
        ]
        Resource = "*"
      },
    ]
  })

  tags = {
    Name      = "${var.project_name}-${var.environment}-kms-dynamodb"
    Component = "kms-dynamodb"
  }
}

resource "aws_kms_alias" "dynamodb" {
  name          = "alias/${var.project_name}-${var.environment}-dynamodb"
  target_key_id = aws_kms_key.dynamodb.key_id
}

resource "aws_kms_key" "elasticache" {
  description             = "Customer-managed KMS key for ElastiCache Redis at-rest encryption (Account and Client clusters)"
  enable_key_rotation     = true
  deletion_window_in_days = 30

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid    = "RootAccountAdmin"
        Effect = "Allow"
        Principal = {
          AWS = "arn:aws:iam::${data.aws_caller_identity.current.account_id}:root"
        }
        Action   = "kms:*"
        Resource = "*"
      },
      {
        Sid    = "ElastiCacheServiceEncryption"
        Effect = "Allow"
        Principal = {
          Service = "elasticache.amazonaws.com"
        }
        Action = [
          "kms:GenerateDataKey*",
          "kms:Decrypt",
          "kms:DescribeKey",
          "kms:CreateGrant",
        ]
        Resource = "*"
      },
    ]
  })

  tags = {
    Name      = "${var.project_name}-${var.environment}-kms-elasticache"
    Component = "kms-elasticache"
  }
}

resource "aws_kms_alias" "elasticache" {
  name          = "alias/${var.project_name}-${var.environment}-elasticache"
  target_key_id = aws_kms_key.elasticache.key_id
}

resource "aws_kms_key" "s3" {
  description             = "Customer-managed KMS key for S3 SSE-KMS encryption (SFTP bucket Phase 5; Documents + Frontend buckets Phase 9; CloudTrail S3 log delivery)"
  enable_key_rotation     = true
  deletion_window_in_days = 30

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid    = "RootAccountAdmin"
        Effect = "Allow"
        Principal = {
          AWS = "arn:aws:iam::${data.aws_caller_identity.current.account_id}:root"
        }
        Action   = "kms:*"
        Resource = "*"
      },
      {
        # CloudTrail requires GenerateDataKey + Decrypt to encrypt its S3 log files
        Sid    = "CloudTrailS3Encryption"
        Effect = "Allow"
        Principal = {
          Service = "cloudtrail.amazonaws.com"
        }
        Action = [
          "kms:GenerateDataKey*",
          "kms:Decrypt",
          "kms:DescribeKey",
        ]
        Resource = "*"
      },
      {
        # CloudFront OAC requires Decrypt + GenerateDataKey to serve SSE-KMS encrypted S3 objects
        Sid    = "CloudFrontOACDecrypt"
        Effect = "Allow"
        Principal = {
          Service = "cloudfront.amazonaws.com"
        }
        Action = [
          "kms:Decrypt",
          "kms:GenerateDataKey*",
        ]
        Resource = "*"
        Condition = {
          StringEquals = {
            "AWS:SourceArn" = "arn:aws:cloudfront::${data.aws_caller_identity.current.account_id}:distribution/${var.cloudfront_distribution_id}"
          }
        }
      },
    ]
  })

  tags = {
    Name      = "${var.project_name}-${var.environment}-kms-s3"
    Component = "kms-s3"
  }
}

resource "aws_kms_alias" "s3" {
  name          = "alias/${var.project_name}-${var.environment}-s3"
  target_key_id = aws_kms_key.s3.key_id
}

resource "aws_kms_key" "secrets_manager" {
  description             = "Customer-managed KMS key for Secrets Manager secrets (RDS password, Redis auth tokens, Phase 6 secrets)"
  enable_key_rotation     = true
  deletion_window_in_days = 30

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid    = "RootAccountAdmin"
        Effect = "Allow"
        Principal = {
          AWS = "arn:aws:iam::${data.aws_caller_identity.current.account_id}:root"
        }
        Action   = "kms:*"
        Resource = "*"
      },
      {
        Sid    = "SecretsManagerServiceEncryption"
        Effect = "Allow"
        Principal = {
          Service = "secretsmanager.amazonaws.com"
        }
        Action = [
          "kms:GenerateDataKey*",
          "kms:Decrypt",
          "kms:DescribeKey",
        ]
        Resource = "*"
      },
    ]
  })

  tags = {
    Name      = "${var.project_name}-${var.environment}-kms-secretsmanager"
    Component = "kms-secretsmanager"
  }
}

resource "aws_kms_alias" "secrets_manager" {
  name          = "alias/${var.project_name}-${var.environment}-secretsmanager"
  target_key_id = aws_kms_key.secrets_manager.key_id
}

# Lambda environment variable KMS key  -  encrypts env vars at rest for all Lambda
# functions. Lambda execution roles receive kms:Decrypt via their IAM policies;
# the key policy only needs root account admin access.
resource "aws_kms_key" "lambda" {
  description             = "Customer-managed KMS key for Lambda environment variable encryption at rest"
  enable_key_rotation     = true
  deletion_window_in_days = 30

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid    = "RootAccountAdmin"
        Effect = "Allow"
        Principal = {
          AWS = "arn:aws:iam::${data.aws_caller_identity.current.account_id}:root"
        }
        Action   = "kms:*"
        Resource = "*"
      },
    ]
  })

  tags = {
    Name      = "${var.project_name}-${var.environment}-kms-lambda"
    Component = "kms-lambda"
  }
}

resource "aws_kms_alias" "lambda" {
  name          = "alias/${var.project_name}-${var.environment}-lambda"
  target_key_id = aws_kms_key.lambda.key_id
}

# CloudWatch Logs KMS key  -  encrypts ECS, Lambda, CloudTrail, and VPC Flow Log groups.
# The logs.<region>.amazonaws.com principal requires a Condition scoped to this account
# and region; without it CloudWatch rejects kms:Encrypt calls at encryption time.
resource "aws_kms_key" "cloudwatch" {
  description             = "Customer-managed KMS key for CloudWatch Logs encryption (ECS, Lambda, CloudTrail, VPC Flow Logs)"
  enable_key_rotation     = true
  deletion_window_in_days = 30

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid    = "RootAccountAdmin"
        Effect = "Allow"
        Principal = {
          AWS = "arn:aws:iam::${data.aws_caller_identity.current.account_id}:root"
        }
        Action   = "kms:*"
        Resource = "*"
      },
      {
        # CloudWatch Logs requires Encrypt/Decrypt/GenerateDataKey to write and read encrypted log events.
        # Condition scopes this grant to log groups in this account + region only.
        Sid    = "CloudWatchLogsEncryption"
        Effect = "Allow"
        Principal = {
          Service = "logs.${var.aws_region}.amazonaws.com"
        }
        Action = [
          "kms:Encrypt",
          "kms:Decrypt",
          "kms:ReEncrypt*",
          "kms:GenerateDataKey*",
          "kms:DescribeKey",
        ]
        Resource = "*"
        Condition = {
          ArnLike = {
            "kms:EncryptionContext:aws:logs:arn" = "arn:aws:logs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:*"
          }
        }
      },
      {
        # SNS requires GenerateDataKey + Decrypt to publish encrypted messages via CloudWatch alarm actions
        Sid    = "SNSEncryption"
        Effect = "Allow"
        Principal = {
          Service = "sns.amazonaws.com"
        }
        Action = [
          "kms:GenerateDataKey*",
          "kms:Decrypt",
          "kms:DescribeKey",
        ]
        Resource = "*"
      },
    ]
  })

  tags = {
    Name      = "${var.project_name}-${var.environment}-kms-cloudwatch"
    Component = "kms-cloudwatch"
  }
}

resource "aws_kms_alias" "cloudwatch" {
  name          = "alias/${var.project_name}-${var.environment}-cloudwatch"
  target_key_id = aws_kms_key.cloudwatch.key_id
}


# =============================================================================
# IAM Roles & Policies  -  Phase 4
# =============================================================================

# Trust Policy Documents (shared across role families)
data "aws_iam_policy_document" "ecs_assume_role" {
  statement {
    effect  = "Allow"
    actions = ["sts:AssumeRole"]

    principals {
      type        = "Service"
      identifiers = ["ecs-tasks.amazonaws.com"]
    }
  }
}

data "aws_iam_policy_document" "lambda_assume_role" {
  statement {
    effect  = "Allow"
    actions = ["sts:AssumeRole"]

    principals {
      type        = "Service"
      identifiers = ["lambda.amazonaws.com"]
    }
  }
}


# --- ECS Account Service Execution Role ---

resource "aws_iam_role" "ecs_execution_role_account" {
  name               = "${var.project_name}-${var.environment}-role-ecs-execution-account"
  assume_role_policy = data.aws_iam_policy_document.ecs_assume_role.json
  description        = "ECS task execution role for Account Service  -  ECR image pull, Secrets Manager secret injection, CloudWatch log stream creation"
}

data "aws_iam_policy_document" "ecs_execution_policy_account" {
  statement {
    sid       = "ECRAuthToken"
    effect    = "Allow"
    actions   = ["ecr:GetAuthorizationToken"]
    resources = ["*"]
  }

  statement {
    sid    = "ECRPullAccountService"
    effect = "Allow"
    actions = [
      "ecr:BatchCheckLayerAvailability",
      "ecr:GetDownloadUrlForLayer",
      "ecr:BatchGetImage",
    ]
    resources = [
      "arn:aws:ecr:${var.aws_region}:${data.aws_caller_identity.current.account_id}:repository/${local.ecr_repo_account_service_name}",
    ]
  }

  statement {
    sid    = "CloudWatchLogsAccount"
    effect = "Allow"
    actions = [
      "logs:CreateLogGroup",
      "logs:CreateLogStream",
      "logs:PutLogEvents",
    ]
    resources = [
      "arn:aws:logs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:log-group:${local.log_group_ecs_account}:*",
    ]
  }

  statement {
    sid       = "SecretsManagerAccountService"
    effect    = "Allow"
    actions   = ["secretsmanager:GetSecretValue"]
    resources = ["arn:aws:secretsmanager:${var.aws_region}:${data.aws_caller_identity.current.account_id}:secret:${local.secrets_prefix_account}/*"]
  }

  statement {
    sid    = "KMSDecryptSecretsManager"
    effect = "Allow"
    actions = [
      "kms:Decrypt",
      "kms:DescribeKey",
    ]
    resources = [aws_kms_key.secrets_manager.arn]
  }
}

resource "aws_iam_policy" "ecs_execution_policy_account" {
  name        = "${var.project_name}-${var.environment}-policy-ecs-execution-account"
  description = "Execution-time permissions for Account Service ECS agent: ECR pull, Secrets Manager injection, CloudWatch log writes"
  policy      = data.aws_iam_policy_document.ecs_execution_policy_account.json
}

resource "aws_iam_role_policy_attachment" "ecs_execution_account" {
  role       = aws_iam_role.ecs_execution_role_account.name
  policy_arn = aws_iam_policy.ecs_execution_policy_account.arn
}

# --- ECS Client Service Execution Role ---

resource "aws_iam_role" "ecs_execution_role_client" {
  name               = "${var.project_name}-${var.environment}-role-ecs-execution-client"
  assume_role_policy = data.aws_iam_policy_document.ecs_assume_role.json
  description        = "ECS task execution role for Client Service  -  ECR image pull, Secrets Manager secret injection (RDS password, Redis auth token), CloudWatch log stream creation"
}

data "aws_iam_policy_document" "ecs_execution_policy_client" {
  statement {
    sid       = "ECRAuthToken"
    effect    = "Allow"
    actions   = ["ecr:GetAuthorizationToken"]
    resources = ["*"]
  }

  statement {
    sid    = "ECRPullClientService"
    effect = "Allow"
    actions = [
      "ecr:BatchCheckLayerAvailability",
      "ecr:GetDownloadUrlForLayer",
      "ecr:BatchGetImage",
    ]
    resources = [
      "arn:aws:ecr:${var.aws_region}:${data.aws_caller_identity.current.account_id}:repository/${local.ecr_repo_client_service_name}",
      "arn:aws:ecr:${var.aws_region}:${data.aws_caller_identity.current.account_id}:repository/${local.ecr_repo_k6_name}",
    ]
  }

  statement {
    sid    = "CloudWatchLogsClient"
    effect = "Allow"
    actions = [
      "logs:CreateLogGroup",
      "logs:CreateLogStream",
      "logs:PutLogEvents",
    ]
    resources = [
      "arn:aws:logs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:log-group:${local.log_group_ecs_client}:*",
      "arn:aws:logs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:log-group:${local.log_group_ecs_k6}:*",
    ]
  }

  statement {
    sid       = "SecretsManagerClientService"
    effect    = "Allow"
    actions   = ["secretsmanager:GetSecretValue"]
    resources = ["arn:aws:secretsmanager:${var.aws_region}:${data.aws_caller_identity.current.account_id}:secret:${local.secrets_prefix_client}/*"]
  }

  statement {
    sid    = "KMSDecryptSecretsManager"
    effect = "Allow"
    actions = [
      "kms:Decrypt",
      "kms:DescribeKey",
    ]
    resources = [aws_kms_key.secrets_manager.arn]
  }
}

resource "aws_iam_policy" "ecs_execution_policy_client" {
  name        = "${var.project_name}-${var.environment}-policy-ecs-execution-client"
  description = "Execution-time permissions for Client Service ECS agent: ECR pull, Secrets Manager injection (RDS password, Redis auth), CloudWatch log writes"
  policy      = data.aws_iam_policy_document.ecs_execution_policy_client.json
}

resource "aws_iam_role_policy_attachment" "ecs_execution_client" {
  role       = aws_iam_role.ecs_execution_role_client.name
  policy_arn = aws_iam_policy.ecs_execution_policy_client.arn
}


# --- ECS Account Service Task Role ---

resource "aws_iam_role" "ecs_task_role_account" {
  name               = "${var.project_name}-${var.environment}-role-ecs-task-account"
  assume_role_policy = data.aws_iam_policy_document.ecs_assume_role.json
  description        = "Runtime role for Account Service container  -  Accounts DynamoDB CRUD, Transactions DynamoDB read/update (agent review dashboard), SQS logging"
}

data "aws_iam_policy_document" "ecs_task_policy_account" {
  statement {
    sid    = "DynamoDBAccountsTableCRUD"
    effect = "Allow"
    actions = [
      "dynamodb:GetItem",
      "dynamodb:PutItem",
      "dynamodb:UpdateItem",
      "dynamodb:DeleteItem",
      "dynamodb:Query",
      "dynamodb:Scan",
    ]
    resources = [
      "arn:aws:dynamodb:${var.aws_region}:${data.aws_caller_identity.current.account_id}:table/${local.dynamodb_table_accounts_name}",
      "arn:aws:dynamodb:${var.aws_region}:${data.aws_caller_identity.current.account_id}:table/${local.dynamodb_table_accounts_name}/index/*",
    ]
  }

  statement {
    sid    = "DynamoDBTransactionsAgentReview"
    effect = "Allow"
    actions = [
      "dynamodb:GetItem",
      "dynamodb:Query",
      "dynamodb:UpdateItem",
    ]
    resources = [
      "arn:aws:dynamodb:${var.aws_region}:${data.aws_caller_identity.current.account_id}:table/${local.dynamodb_table_transactions_name}",
      "arn:aws:dynamodb:${var.aws_region}:${data.aws_caller_identity.current.account_id}:table/${local.dynamodb_table_transactions_name}/index/*",
    ]
  }

  statement {
    sid     = "SQSSendToLoggingQueue"
    effect  = "Allow"
    actions = ["sqs:SendMessage"]
    resources = [
      "arn:aws:sqs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:${local.sqs_queue_logging_name}",
    ]
  }

  statement {
    sid    = "KMSAccessDynamoDB"
    effect = "Allow"
    actions = [
      "kms:Decrypt",
      "kms:GenerateDataKey*",
      "kms:DescribeKey",
    ]
    resources = [
      aws_kms_key.dynamodb.arn,
    ]
  }
}

resource "aws_iam_policy" "ecs_task_policy_account" {
  name        = "${var.project_name}-${var.environment}-policy-ecs-task-account"
  description = "Runtime permissions for Account Service container: Accounts DynamoDB CRUD, Transactions DynamoDB read/update (agent review), SQS logging"
  policy      = data.aws_iam_policy_document.ecs_task_policy_account.json
}

resource "aws_iam_role_policy_attachment" "ecs_task_account" {
  role       = aws_iam_role.ecs_task_role_account.name
  policy_arn = aws_iam_policy.ecs_task_policy_account.arn
}

# --- ECS Client Service Task Role ---

resource "aws_iam_role" "ecs_task_role_client" {
  name               = "${var.project_name}-${var.environment}-role-ecs-task-client"
  assume_role_policy = data.aws_iam_policy_document.ecs_assume_role.json
  description        = "Runtime role for Client Service container  -  SQS logging only. RDS credentials injected at startup via execution role; no IAM auth for RDS."
}

data "aws_iam_policy_document" "ecs_task_policy_client" {
  statement {
    sid     = "SQSSendToLoggingQueue"
    effect  = "Allow"
    actions = ["sqs:SendMessage"]
    resources = [
      "arn:aws:sqs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:${local.sqs_queue_logging_name}",
    ]
  }

  statement {
    sid     = "SQSSendToEmailQueue"
    effect  = "Allow"
    actions = ["sqs:SendMessage"]
    resources = [
      "arn:aws:sqs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:${local.sqs_queue_email_notifications_name}",
    ]
  }

  statement {
    sid    = "SQSConsumeReassignmentQueue"
    effect = "Allow"
    actions = [
      "sqs:ReceiveMessage",
      "sqs:DeleteMessage",
      "sqs:GetQueueAttributes",
    ]
    resources = [
      "arn:aws:sqs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:${local.sqs_queue_reassignment_name}",
    ]
  }

  statement {
    sid    = "KMSAccessDynamoDB"
    effect = "Allow"
    actions = [
      "kms:Decrypt",
      "kms:GenerateDataKey*",
      "kms:DescribeKey",
    ]
    resources = [
      aws_kms_key.dynamodb.arn,
    ]
  }

  statement {
    sid     = "DynamoDBLogsQueryByClient"
    effect  = "Allow"
    actions = ["dynamodb:Query"]
    resources = [
      # Allows Client Service to query Logs table by client_id via ClientIndex GSI
      # ARN constructed locally (Phase 9 Addition B)  -  naming convention matches data-layer module
      local.dynamodb_table_logs_arn,
      "${local.dynamodb_table_logs_arn}/index/ClientIndex",
    ]
  }
}

resource "aws_iam_policy" "ecs_task_policy_client" {
  name        = "${var.project_name}-${var.environment}-policy-ecs-task-client"
  description = "Runtime permissions for Client Service container: SQS logging + Logs DynamoDB query. Client data stored in Aurora RDS."
  policy      = data.aws_iam_policy_document.ecs_task_policy_client.json
}

resource "aws_iam_role_policy_attachment" "ecs_task_client" {
  role       = aws_iam_role.ecs_task_role_client.name
  policy_arn = aws_iam_policy.ecs_task_policy_client.arn
}


# --- Lambda 2: Logging Lambda ---

resource "aws_iam_role" "lambda_execution_role_logging" {
  name               = "${var.project_name}-${var.environment}-role-lambda-logging"
  assume_role_policy = data.aws_iam_policy_document.lambda_assume_role.json
  description        = "Execution role for Logging Lambda  -  SQS Logging queue consumer, DynamoDB Logs table writer"
}

data "aws_iam_policy_document" "lambda_policy_logging" {
  statement {
    sid    = "CloudWatchLogs"
    effect = "Allow"
    actions = [
      "logs:CreateLogGroup",
      "logs:CreateLogStream",
      "logs:PutLogEvents",
    ]
    resources = [
      "arn:aws:logs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:log-group:${local.log_group_lambda_logging}:*",
    ]
  }

  statement {
    sid    = "SQSConsumeLoggingQueue"
    effect = "Allow"
    actions = [
      "sqs:ReceiveMessage",
      "sqs:DeleteMessage",
      "sqs:GetQueueAttributes",
    ]
    resources = [
      "arn:aws:sqs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:${local.sqs_queue_logging_name}",
    ]
  }

  statement {
    sid     = "DynamoDBWriteLogsTable"
    effect  = "Allow"
    actions = ["dynamodb:PutItem"]
    resources = [
      "arn:aws:dynamodb:${var.aws_region}:${data.aws_caller_identity.current.account_id}:table/${local.dynamodb_table_logs_name}",
    ]
  }

  # Required for the Transactions DynamoDB stream → Logging Lambda event source
  # mapping (Phase 10). Lambda needs these permissions to poll the stream shard.
  statement {
    sid    = "DynamoDBStreamsRead"
    effect = "Allow"
    actions = [
      "dynamodb:GetRecords",
      "dynamodb:GetShardIterator",
      "dynamodb:DescribeStream",
      "dynamodb:ListStreams",
    ]
    resources = [
      "arn:aws:dynamodb:${var.aws_region}:${data.aws_caller_identity.current.account_id}:table/${local.dynamodb_table_transactions_name}/stream/*",
    ]
  }

  statement {
    sid    = "KMSAccessDynamoDB"
    effect = "Allow"
    actions = [
      "kms:Decrypt",
      "kms:GenerateDataKey*",
      "kms:DescribeKey",
    ]
    resources = [
      aws_kms_key.dynamodb.arn,
    ]
  }

  statement {
    sid       = "KMSDecryptLambdaEnvVars"
    effect    = "Allow"
    actions   = ["kms:Decrypt"]
    resources = [aws_kms_key.lambda.arn]
  }
}

resource "aws_iam_policy" "lambda_policy_logging" {
  name        = "${var.project_name}-${var.environment}-policy-lambda-logging"
  description = "Permissions for Logging Lambda: SQS Logging queue consumer (receive/delete), DynamoDB Logs table writer (PutItem only)"
  policy      = data.aws_iam_policy_document.lambda_policy_logging.json
}

resource "aws_iam_role_policy_attachment" "lambda_logging" {
  role       = aws_iam_role.lambda_execution_role_logging.name
  policy_arn = aws_iam_policy.lambda_policy_logging.arn
}

# --- Lambda 3: User Lambda ---

resource "aws_iam_role" "lambda_execution_role_user" {
  name               = "${var.project_name}-${var.environment}-role-lambda-user"
  assume_role_policy = data.aws_iam_policy_document.lambda_assume_role.json
  description        = "Execution role for User Lambda  -  Cognito Admin API for user lifecycle, User DynamoDB for CRM metadata"
}

data "aws_iam_policy_document" "lambda_policy_user" {
  statement {
    sid    = "CloudWatchLogs"
    effect = "Allow"
    actions = [
      "logs:CreateLogGroup",
      "logs:CreateLogStream",
      "logs:PutLogEvents",
    ]
    resources = [
      "arn:aws:logs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:log-group:${local.log_group_lambda_user}:*",
    ]
  }

  statement {
    sid    = "CognitoAdminUserManagement"
    effect = "Allow"
    actions = [
      "cognito-idp:AdminCreateUser",
      "cognito-idp:AdminSetUserPassword",
      "cognito-idp:AdminDisableUser",
      "cognito-idp:AdminEnableUser",
      "cognito-idp:AdminDeleteUser",
      "cognito-idp:AdminUpdateUserAttributes",
      "cognito-idp:AdminInitiateAuth",
      "cognito-idp:AdminGetUser",
      "cognito-idp:AdminAddUserToGroup",
      "cognito-idp:AdminRemoveUserFromGroup",
      "cognito-idp:AdminResetUserPassword",
    ]
    resources = [
      var.cognito_user_pool_arn,
    ]
  }

  statement {
    sid    = "DynamoDBUsersTable"
    effect = "Allow"
    actions = [
      "dynamodb:PutItem",
      "dynamodb:UpdateItem",
      "dynamodb:DeleteItem",
      "dynamodb:GetItem",
      "dynamodb:Query",
      "dynamodb:Scan",
    ]
    resources = [
      "arn:aws:dynamodb:${var.aws_region}:${data.aws_caller_identity.current.account_id}:table/${local.dynamodb_table_users_name}",
      "arn:aws:dynamodb:${var.aws_region}:${data.aws_caller_identity.current.account_id}:table/${local.dynamodb_table_users_name}/index/*",
    ]
  }

  statement {
    sid     = "SQSSendToReassignmentQueue"
    effect  = "Allow"
    actions = ["sqs:SendMessage"]
    resources = [
      "arn:aws:sqs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:${local.sqs_queue_reassignment_name}",
    ]
  }

  statement {
    sid    = "KMSAccessDynamoDB"
    effect = "Allow"
    actions = [
      "kms:Decrypt",
      "kms:GenerateDataKey*",
      "kms:DescribeKey",
    ]
    resources = [
      aws_kms_key.dynamodb.arn,
    ]
  }

  statement {
    sid       = "KMSDecryptLambdaEnvVars"
    effect    = "Allow"
    actions   = ["kms:Decrypt"]
    resources = [aws_kms_key.lambda.arn]
  }
}

resource "aws_iam_policy" "lambda_policy_user" {
  name        = "${var.project_name}-${var.environment}-policy-lambda-user"
  description = "Permissions for User Lambda: Cognito Admin API (full user lifecycle), User DynamoDB (CRM metadata), SQS reassignment queue (publish on agent disable)."
  policy      = data.aws_iam_policy_document.lambda_policy_user.json
}

resource "aws_iam_role_policy_attachment" "lambda_user" {
  role       = aws_iam_role.lambda_execution_role_user.name
  policy_arn = aws_iam_policy.lambda_policy_user.arn
}

# --- Lambda 4: SFTP Fetch Lambda ---

resource "aws_iam_role" "lambda_execution_role_sftp_fetch" {
  name               = "${var.project_name}-${var.environment}-role-lambda-sftp-fetch"
  assume_role_policy = data.aws_iam_policy_document.lambda_assume_role.json
  description        = "Execution role for SFTP Fetch Lambda  -  Transfer Family endpoint resolution, Secrets Manager SSH key, EventBridge publish"
}

data "aws_iam_policy_document" "lambda_policy_sftp_fetch" {
  statement {
    sid    = "CloudWatchLogs"
    effect = "Allow"
    actions = [
      "logs:CreateLogGroup",
      "logs:CreateLogStream",
      "logs:PutLogEvents",
    ]
    resources = [
      "arn:aws:logs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:log-group:${local.log_group_lambda_sftp_fetch}:*",
    ]
  }

  statement {
    sid     = "TransferFamilyDescribeServer"
    effect  = "Allow"
    actions = ["transfer:DescribeServer"]
    resources = [
      "arn:aws:transfer:${var.aws_region}:${data.aws_caller_identity.current.account_id}:server/*",
    ]
  }

  statement {
    sid     = "SecretsManagerSFTPKey"
    effect  = "Allow"
    actions = ["secretsmanager:GetSecretValue"]
    resources = [
      "arn:aws:secretsmanager:${var.aws_region}:${data.aws_caller_identity.current.account_id}:secret:${local.secrets_prefix_sftp}/*",
    ]
  }

  statement {
    sid     = "S3ListSFTPBucket"
    effect  = "Allow"
    actions = ["s3:ListBucket"]
    resources = [
      "arn:aws:s3:::${local.s3_bucket_sftp_name}",
    ]
  }

  statement {
    sid    = "S3AccessSFTPTransactionFiles"
    effect = "Allow"
    actions = [
      "s3:GetObject",
      "s3:PutObject",
      "s3:DeleteObject",
      "s3:CopyObject",
    ]
    resources = [
      "arn:aws:s3:::${local.s3_bucket_sftp_name}/transactions/*",
    ]
  }

  statement {
    sid    = "KMSAccessS3"
    effect = "Allow"
    actions = [
      "kms:Decrypt",
      "kms:GenerateDataKey*",
      "kms:DescribeKey",
    ]
    resources = [
      aws_kms_key.s3.arn,
    ]
  }

  statement {
    sid    = "DynamoDBTransactionsWrite"
    effect = "Allow"
    actions = [
      "dynamodb:PutItem",
      "dynamodb:BatchWriteItem",
    ]
    resources = [
      "arn:aws:dynamodb:${var.aws_region}:${data.aws_caller_identity.current.account_id}:table/${local.dynamodb_table_transactions_name}",
    ]
  }

  statement {
    sid    = "KMSAccessDynamoDB"
    effect = "Allow"
    actions = [
      "kms:Decrypt",
      "kms:GenerateDataKey*",
      "kms:DescribeKey",
    ]
    resources = [
      aws_kms_key.dynamodb.arn,
    ]
  }

  statement {
    sid     = "EventBridgePublish"
    effect  = "Allow"
    actions = ["events:PutEvents"]
    resources = [
      "arn:aws:events:${var.aws_region}:${data.aws_caller_identity.current.account_id}:event-bus/default",
    ]
  }

  statement {
    sid       = "KMSDecryptLambdaEnvVars"
    effect    = "Allow"
    actions   = ["kms:Decrypt"]
    resources = [aws_kms_key.lambda.arn]
  }
}

resource "aws_iam_policy" "lambda_policy_sftp_fetch" {
  name        = "${var.project_name}-${var.environment}-policy-lambda-sftp-fetch"
  description = "Permissions for SFTP Fetch Lambda: Transfer Family server describe, Secrets Manager SSH key, S3 SFTP bucket (list + read + tag for idempotency), EventBridge publish"
  policy      = data.aws_iam_policy_document.lambda_policy_sftp_fetch.json
}

resource "aws_iam_role_policy_attachment" "lambda_sftp_fetch" {
  role       = aws_iam_role.lambda_execution_role_sftp_fetch.name
  policy_arn = aws_iam_policy.lambda_policy_sftp_fetch.arn
}

# --- Lambda 4b: S3 Ingest Lambda ---

resource "aws_iam_role" "lambda_execution_role_s3_ingest" {
  name               = "${var.project_name}-${var.environment}-role-lambda-s3-ingest"
  assume_role_policy = data.aws_iam_policy_document.lambda_assume_role.json
  description        = "Execution role for S3 Ingest Lambda  -  S3 SFTP bucket read/write, DynamoDB Transactions write, EventBridge publish"
}

data "aws_iam_policy_document" "lambda_policy_s3_ingest" {
  statement {
    sid    = "CloudWatchLogs"
    effect = "Allow"
    actions = [
      "logs:CreateLogGroup",
      "logs:CreateLogStream",
      "logs:PutLogEvents",
    ]
    resources = [
      "arn:aws:logs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:log-group:${local.log_group_lambda_s3_ingest}:*",
    ]
  }

  statement {
    sid     = "S3ListSFTPBucket"
    effect  = "Allow"
    actions = ["s3:ListBucket"]
    resources = [
      "arn:aws:s3:::${local.s3_bucket_sftp_name}",
    ]
  }

  statement {
    sid    = "S3AccessSFTPTransactionFiles"
    effect = "Allow"
    actions = [
      "s3:GetObject",
      "s3:PutObject",
      "s3:DeleteObject",
      "s3:CopyObject",
    ]
    resources = [
      "arn:aws:s3:::${local.s3_bucket_sftp_name}/transactions/*",
    ]
  }

  statement {
    sid    = "KMSAccessS3"
    effect = "Allow"
    actions = [
      "kms:Decrypt",
      "kms:GenerateDataKey*",
      "kms:DescribeKey",
    ]
    resources = [
      aws_kms_key.s3.arn,
    ]
  }

  statement {
    sid    = "DynamoDBTransactionsWrite"
    effect = "Allow"
    actions = [
      "dynamodb:PutItem",
      "dynamodb:BatchWriteItem",
    ]
    resources = [
      "arn:aws:dynamodb:${var.aws_region}:${data.aws_caller_identity.current.account_id}:table/${local.dynamodb_table_transactions_name}",
    ]
  }

  statement {
    sid    = "KMSAccessDynamoDB"
    effect = "Allow"
    actions = [
      "kms:Decrypt",
      "kms:GenerateDataKey*",
      "kms:DescribeKey",
    ]
    resources = [
      aws_kms_key.dynamodb.arn,
    ]
  }

  statement {
    sid     = "EventBridgePublish"
    effect  = "Allow"
    actions = ["events:PutEvents"]
    resources = [
      "arn:aws:events:${var.aws_region}:${data.aws_caller_identity.current.account_id}:event-bus/default",
    ]
  }

  statement {
    sid       = "KMSDecryptLambdaEnvVars"
    effect    = "Allow"
    actions   = ["kms:Decrypt"]
    resources = [aws_kms_key.lambda.arn]
  }
}

resource "aws_iam_policy" "lambda_policy_s3_ingest" {
  name        = "${var.project_name}-${var.environment}-policy-lambda-s3-ingest"
  description = "Permissions for S3 Ingest Lambda: S3 SFTP bucket read/write/move, DynamoDB Transactions write, EventBridge publish"
  policy      = data.aws_iam_policy_document.lambda_policy_s3_ingest.json
}

resource "aws_iam_role_policy_attachment" "lambda_s3_ingest" {
  role       = aws_iam_role.lambda_execution_role_s3_ingest.name
  policy_arn = aws_iam_policy.lambda_policy_s3_ingest.arn
}

# --- Lambda 5: Anomaly Detection Lambda ---

resource "aws_iam_role" "lambda_execution_role_anomaly_detection" {
  name               = "${var.project_name}-${var.environment}-role-lambda-anomaly-detection"
  assume_role_policy = data.aws_iam_policy_document.lambda_assume_role.json
  description        = "Execution role for Anomaly Detection Lambda  -  Transactions DynamoDB (read baseline + write result), SQS Fraud Notification queue producer"
}

data "aws_iam_policy_document" "lambda_policy_anomaly_detection" {
  statement {
    sid    = "CloudWatchLogs"
    effect = "Allow"
    actions = [
      "logs:CreateLogGroup",
      "logs:CreateLogStream",
      "logs:PutLogEvents",
    ]
    resources = [
      "arn:aws:logs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:log-group:${local.log_group_lambda_anomaly}:*",
    ]
  }

  statement {
    sid    = "DynamoDBTransactionsReadBaseline"
    effect = "Allow"
    actions = [
      "dynamodb:GetItem",
      "dynamodb:Query",
    ]
    resources = [
      "arn:aws:dynamodb:${var.aws_region}:${data.aws_caller_identity.current.account_id}:table/${local.dynamodb_table_transactions_name}",
      "arn:aws:dynamodb:${var.aws_region}:${data.aws_caller_identity.current.account_id}:table/${local.dynamodb_table_transactions_name}/index/*",
    ]
  }

  statement {
    sid    = "DynamoDBTransactionsWriteResult"
    effect = "Allow"
    actions = [
      "dynamodb:PutItem",
      "dynamodb:UpdateItem",
    ]
    resources = [
      "arn:aws:dynamodb:${var.aws_region}:${data.aws_caller_identity.current.account_id}:table/${local.dynamodb_table_transactions_name}",
    ]
  }

  statement {
    sid     = "SQSSendFraudNotification"
    effect  = "Allow"
    actions = ["sqs:SendMessage"]
    resources = [
      "arn:aws:sqs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:${local.sqs_queue_fraud_notification_name}",
    ]
  }

  statement {
    sid    = "KMSAccessDynamoDB"
    effect = "Allow"
    actions = [
      "kms:Decrypt",
      "kms:GenerateDataKey*",
      "kms:DescribeKey",
    ]
    resources = [
      aws_kms_key.dynamodb.arn,
    ]
  }

  statement {
    sid       = "KMSDecryptLambdaEnvVars"
    effect    = "Allow"
    actions   = ["kms:Decrypt"]
    resources = [aws_kms_key.lambda.arn]
  }
}

resource "aws_iam_policy" "lambda_policy_anomaly_detection" {
  name        = "${var.project_name}-${var.environment}-policy-lambda-anomaly-detection"
  description = "Permissions for Anomaly Detection Lambda: Transactions DynamoDB (read historical baseline, write scored result), SQS Fraud Notification queue producer"
  policy      = data.aws_iam_policy_document.lambda_policy_anomaly_detection.json
}

resource "aws_iam_role_policy_attachment" "lambda_anomaly_detection" {
  role       = aws_iam_role.lambda_execution_role_anomaly_detection.name
  policy_arn = aws_iam_policy.lambda_policy_anomaly_detection.arn
}

# --- Lambda 6: Email Lambda ---

resource "aws_iam_role" "lambda_execution_role_email" {
  name               = "${var.project_name}-${var.environment}-role-lambda-email"
  assume_role_policy = data.aws_iam_policy_document.lambda_assume_role.json
  description        = "Execution role for Email Lambda  -  SQS email-notifications queue consumer, SES send"
}

data "aws_iam_policy_document" "lambda_policy_email" {
  statement {
    sid    = "CloudWatchLogs"
    effect = "Allow"
    actions = [
      "logs:CreateLogGroup",
      "logs:CreateLogStream",
      "logs:PutLogEvents",
    ]
    resources = [
      "arn:aws:logs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:log-group:${local.log_group_lambda_email}:*",
    ]
  }

  statement {
    sid    = "SQSConsumeEmailQueue"
    effect = "Allow"
    actions = [
      "sqs:ReceiveMessage",
      "sqs:DeleteMessage",
      "sqs:GetQueueAttributes",
    ]
    resources = [
      "arn:aws:sqs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:${local.sqs_queue_email_notifications_name}",
    ]
  }

  statement {
    sid    = "SESSendEmail"
    effect = "Allow"
    actions = [
      "ses:SendEmail",
      "ses:SendRawEmail",
    ]
    resources = [
      var.ses_identity_arn,
    ]
  }

  statement {
    sid       = "KMSDecryptLambdaEnvVars"
    effect    = "Allow"
    actions   = ["kms:Decrypt"]
    resources = [aws_kms_key.lambda.arn]
  }
}

# --- Lambda: Fraud AI Explainer Lambda ---
# Consumes raw anomaly payloads from fraud_notification queue, queries DynamoDB transactions
# table (Query on hash key) to resolve agent_id, gets agent email from users table (GetItem),
# calls Bedrock Haiku to generate a plain-English explanation, then forwards a formatted
# { to, subject, body } email payload to the email_notifications queue.

resource "aws_iam_role" "lambda_execution_role_fraud_ai_explainer" {
  name               = "${var.project_name}-${var.environment}-role-lambda-fraud-ai-explainer"
  assume_role_policy = data.aws_iam_policy_document.lambda_assume_role.json
  description        = "Execution role for Fraud AI Explainer Lambda  -  consumes fraud_notification, resolves agent email via DynamoDB, calls Bedrock Haiku, sends to email_notifications"
}

data "aws_iam_policy_document" "lambda_policy_fraud_ai_explainer" {
  statement {
    sid     = "CloudWatchLogs"
    effect  = "Allow"
    actions = ["logs:CreateLogGroup", "logs:CreateLogStream", "logs:PutLogEvents"]
    resources = [
      "arn:aws:logs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:log-group:${local.log_group_lambda_fraud_ai_explainer}:*",
    ]
  }

  # Reads raw anomaly payloads from fraud_notification queue
  statement {
    sid     = "SQSConsumeFraudNotification"
    effect  = "Allow"
    actions = ["sqs:ReceiveMessage", "sqs:DeleteMessage", "sqs:GetQueueAttributes"]
    resources = [
      "arn:aws:sqs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:${local.sqs_queue_fraud_notification_name}",
    ]
  }

  # Forwards formatted { to, subject, body } email payload to email_notifications queue
  statement {
    sid     = "SQSSendEmailNotifications"
    effect  = "Allow"
    actions = ["sqs:SendMessage"]
    resources = [
      "arn:aws:sqs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:${local.sqs_queue_email_notifications_name}",
    ]
  }

  # Sends unrecoverable fraud alert payloads to permanent errors queue for ops visibility
  statement {
    sid     = "SQSSendFraudPermanentErrors"
    effect  = "Allow"
    actions = ["sqs:SendMessage"]
    resources = [
      "arn:aws:sqs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:${local.sqs_queue_fraud_permanent_errors_name}",
    ]
  }

  # Query transactions table by transaction_id (hash key) to retrieve agent_id,
  # query ClientTimeIndex GSI to fetch client transaction history for AI context,
  # and UpdateItem to write back aiExplanation + AI decision after Bedrock evaluates it.
  # Transactions table has composite key (transaction_id + timestamp); Query on hash key
  # alone returns exactly one item since transaction_id is a UUID.
  statement {
    sid     = "DynamoDBTransactionsQueryAndUpdate"
    effect  = "Allow"
    actions = ["dynamodb:Query", "dynamodb:UpdateItem"]
    resources = [
      "arn:aws:dynamodb:${var.aws_region}:${data.aws_caller_identity.current.account_id}:table/${local.dynamodb_table_transactions_name}",
      "arn:aws:dynamodb:${var.aws_region}:${data.aws_caller_identity.current.account_id}:table/${local.dynamodb_table_transactions_name}/index/ClientTimeIndex",
    ]
  }

  # GetItem on users table to resolve agent email (userId = agent_id from transactions)
  statement {
    sid     = "DynamoDBUsersGetEmail"
    effect  = "Allow"
    actions = ["dynamodb:GetItem"]
    resources = [
      "arn:aws:dynamodb:${var.aws_region}:${data.aws_caller_identity.current.account_id}:table/${local.dynamodb_table_users_name}",
    ]
  }

  # KMS decrypt for both DynamoDB tables (customer-managed key)
  statement {
    sid     = "KMSDecryptDynamoDB"
    effect  = "Allow"
    actions = ["kms:Decrypt", "kms:GenerateDataKey*", "kms:DescribeKey"]
    resources = [
      aws_kms_key.dynamodb.arn,
    ]
  }

  # Bedrock Converse API — scoped to inference profile ARN (required for Claude 4.x models)
  # global.anthropic.claude-haiku-4-5-20251001-v1:0 uses a cross-region inference profile
  statement {
    sid     = "BedrockInvokeHaiku"
    effect  = "Allow"
    actions = ["bedrock:InvokeModel", "bedrock:Converse"]
    resources = [
      # Inference profile ARN (used to invoke via converse)
      "arn:aws:bedrock:ap-southeast-1:${data.aws_caller_identity.current.account_id}:inference-profile/global.anthropic.claude-haiku-4-5-20251001-v1:0",
      # Foundation model ARN — wildcard region required because the global cross-region inference
      # profile routes dynamically across AWS regions; the IAM resource check uses varying
      # region/account combinations depending on the routing path (ap-southeast-1::, :::, etc.)
      "arn:aws:bedrock:*::foundation-model/anthropic.claude-haiku-4-5-20251001-v1:0",
    ]
  }

  statement {
    sid       = "KMSDecryptLambdaEnvVars"
    effect    = "Allow"
    actions   = ["kms:Decrypt"]
    resources = [aws_kms_key.lambda.arn]
  }
}

resource "aws_iam_policy" "lambda_policy_fraud_ai_explainer" {
  name        = "${var.project_name}-${var.environment}-policy-lambda-fraud-ai-explainer"
  description = "Fraud AI Explainer Lambda: consume fraud_notification, DynamoDB agent lookup, Bedrock Haiku, send to email_notifications"
  policy      = data.aws_iam_policy_document.lambda_policy_fraud_ai_explainer.json
}

resource "aws_iam_role_policy_attachment" "lambda_fraud_ai_explainer" {
  role       = aws_iam_role.lambda_execution_role_fraud_ai_explainer.name
  policy_arn = aws_iam_policy.lambda_policy_fraud_ai_explainer.arn
}


resource "aws_iam_policy" "lambda_policy_email" {
  name        = "${var.project_name}-${var.environment}-policy-lambda-email"
  description = "Permissions for Email Lambda: SQS email-notifications queue consumer (receive/delete), SES send"
  policy      = data.aws_iam_policy_document.lambda_policy_email.json
}

resource "aws_iam_role_policy_attachment" "lambda_email" {
  role       = aws_iam_role.lambda_execution_role_email.name
  policy_arn = aws_iam_policy.lambda_policy_email.arn
}

# --- Lambda 8: Transaction Query Lambda ---

resource "aws_iam_role" "lambda_execution_role_transaction_query" {
  name               = "${var.project_name}-${var.environment}-role-lambda-txn-query"
  assume_role_policy = data.aws_iam_policy_document.lambda_assume_role.json
  description        = "Execution role for Transaction Query Lambda - DynamoDB read (GetItem + Query ClientTimeIndex + GlobalTimeIndex + Scan), CloudWatch Logs"
}

data "aws_iam_policy_document" "lambda_policy_transaction_query" {
  statement {
    sid    = "CloudWatchLogs"
    effect = "Allow"
    actions = [
      "logs:CreateLogGroup",
      "logs:CreateLogStream",
      "logs:PutLogEvents",
    ]
    resources = [
      "arn:aws:logs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:log-group:/aws/lambda/${var.project_name}-${var.environment}-transaction-query:*",
    ]
  }

  statement {
    sid    = "DynamoDBTransactionsRead"
    effect = "Allow"
    actions = [
      "dynamodb:GetItem",
      "dynamodb:Query",
      "dynamodb:Scan",
      "dynamodb:UpdateItem",
    ]
    resources = [
      "arn:aws:dynamodb:${var.aws_region}:${data.aws_caller_identity.current.account_id}:table/${local.dynamodb_table_transactions_name}",
      "arn:aws:dynamodb:${var.aws_region}:${data.aws_caller_identity.current.account_id}:table/${local.dynamodb_table_transactions_name}/index/*",
    ]
  }

  statement {
    sid     = "SQSEmailNotifications"
    effect  = "Allow"
    actions = ["sqs:SendMessage"]
    resources = [
      "arn:aws:sqs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:${local.sqs_queue_email_notifications_name}",
    ]
  }

  statement {
    sid    = "KMSAccessDynamoDB"
    effect = "Allow"
    actions = [
      "kms:Decrypt",
      "kms:GenerateDataKey*",
      "kms:DescribeKey",
    ]
    resources = [
      aws_kms_key.dynamodb.arn,
    ]
  }

  statement {
    sid       = "KMSDecryptLambdaEnvVars"
    effect    = "Allow"
    actions   = ["kms:Decrypt"]
    resources = [aws_kms_key.lambda.arn]
  }
}

resource "aws_iam_policy" "lambda_policy_transaction_query" {
  name        = "${var.project_name}-${var.environment}-policy-lambda-txn-query"
  description = "Permissions for Transaction Query Lambda: DynamoDB Transactions read + UpdateItem, SQS email notifications, CloudWatch Logs"
  policy      = data.aws_iam_policy_document.lambda_policy_transaction_query.json
}

resource "aws_iam_role_policy_attachment" "lambda_transaction_query" {
  role       = aws_iam_role.lambda_execution_role_transaction_query.name
  policy_arn = aws_iam_policy.lambda_policy_transaction_query.arn
}

# --- Lambda 9: Audit Query Lambda ---

resource "aws_iam_role" "lambda_execution_role_audit_query" {
  name               = "${var.project_name}-${var.environment}-role-lambda-audit-query"
  assume_role_policy = data.aws_iam_policy_document.lambda_assume_role.json
  description        = "Execution role for Audit Query Lambda - DynamoDB Logs read (Query via indexes), KMS decrypt, CloudWatch Logs"
}

data "aws_iam_policy_document" "lambda_policy_audit_query" {
  statement {
    sid    = "CloudWatchLogs"
    effect = "Allow"
    actions = [
      "logs:CreateLogGroup",
      "logs:CreateLogStream",
      "logs:PutLogEvents",
    ]
    resources = [
      "arn:aws:logs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:log-group:/aws/lambda/${var.project_name}-${var.environment}-audit-query:*",
    ]
  }

  statement {
    sid    = "DynamoDBLogsRead"
    effect = "Allow"
    actions = [
      "dynamodb:Query",
    ]
    resources = [
      "arn:aws:dynamodb:${var.aws_region}:${data.aws_caller_identity.current.account_id}:table/${local.dynamodb_table_logs_name}",
      "arn:aws:dynamodb:${var.aws_region}:${data.aws_caller_identity.current.account_id}:table/${local.dynamodb_table_logs_name}/index/*",
    ]
  }

  statement {
    sid    = "KMSAccessDynamoDB"
    effect = "Allow"
    actions = [
      "kms:Decrypt",
      "kms:GenerateDataKey*",
      "kms:DescribeKey",
    ]
    resources = [
      aws_kms_key.dynamodb.arn,
    ]
  }

  statement {
    sid       = "KMSDecryptLambdaEnvVars"
    effect    = "Allow"
    actions   = ["kms:Decrypt"]
    resources = [aws_kms_key.lambda.arn]
  }
}

resource "aws_iam_policy" "lambda_policy_audit_query" {
  name        = "${var.project_name}-${var.environment}-policy-lambda-audit-query"
  description = "Permissions for Audit Query Lambda: DynamoDB Logs Query + index Query + KMS decrypt + CloudWatch Logs"
  policy      = data.aws_iam_policy_document.lambda_policy_audit_query.json
}

resource "aws_iam_role_policy_attachment" "lambda_audit_query" {
  role       = aws_iam_role.lambda_execution_role_audit_query.name
  policy_arn = aws_iam_policy.lambda_policy_audit_query.arn
}

# --- Lambda 10: Transaction Outbox Poller Lambda ---

resource "aws_iam_role" "lambda_execution_role_outbox_poller" {
  name               = "${var.project_name}-${var.environment}-role-lambda-outbox-poller"
  assume_role_policy = data.aws_iam_policy_document.lambda_assume_role.json
  description        = "Execution role for Transaction Outbox Poller Lambda - scans PENDING outbox entries, publishes to SQS logging queue, marks PROCESSED"
}

data "aws_iam_policy_document" "lambda_policy_outbox_poller" {
  statement {
    sid    = "CloudWatchLogs"
    effect = "Allow"
    actions = [
      "logs:CreateLogGroup",
      "logs:CreateLogStream",
      "logs:PutLogEvents",
    ]
    resources = [
      "arn:aws:logs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:log-group:/aws/lambda/${var.project_name}-${var.environment}-outbox-poller:*",
    ]
  }

  statement {
    sid    = "DynamoDBOutboxReadWrite"
    effect = "Allow"
    actions = [
      "dynamodb:Query",
      "dynamodb:UpdateItem",
    ]
    resources = [
      "arn:aws:dynamodb:${var.aws_region}:${data.aws_caller_identity.current.account_id}:table/${local.dynamodb_table_transaction_outbox_name}",
      "arn:aws:dynamodb:${var.aws_region}:${data.aws_caller_identity.current.account_id}:table/${local.dynamodb_table_transaction_outbox_name}/index/*",
    ]
  }

  statement {
    sid     = "SQSSendMessageLogging"
    effect  = "Allow"
    actions = ["sqs:SendMessage"]
    resources = [
      "arn:aws:sqs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:${local.sqs_queue_logging_name}",
    ]
  }

  statement {
    sid    = "KMSAccessDynamoDB"
    effect = "Allow"
    actions = [
      "kms:Decrypt",
      "kms:GenerateDataKey*",
      "kms:DescribeKey",
    ]
    resources = [
      aws_kms_key.dynamodb.arn,
    ]
  }

  statement {
    sid       = "KMSDecryptLambdaEnvVars"
    effect    = "Allow"
    actions   = ["kms:Decrypt"]
    resources = [aws_kms_key.lambda.arn]
  }
}

resource "aws_iam_policy" "lambda_policy_outbox_poller" {
  name        = "${var.project_name}-${var.environment}-policy-lambda-outbox-poller"
  description = "Permissions for Transaction Outbox Poller Lambda: DynamoDB outbox Query+Update, SQS logging SendMessage, KMS decrypt, CloudWatch Logs"
  policy      = data.aws_iam_policy_document.lambda_policy_outbox_poller.json
}

resource "aws_iam_role_policy_attachment" "lambda_outbox_poller" {
  role       = aws_iam_role.lambda_execution_role_outbox_poller.name
  policy_arn = aws_iam_policy.lambda_policy_outbox_poller.arn
}



# --- GitHub Actions Deploy Role ---

data "aws_iam_openid_connect_provider" "github_actions" {
  url = "https://token.actions.githubusercontent.com"
}

data "aws_iam_policy_document" "github_actions_assume_role" {
  statement {
    effect  = "Allow"
    actions = ["sts:AssumeRoleWithWebIdentity"]
    principals {
      type        = "Federated"
      identifiers = [data.aws_iam_openid_connect_provider.github_actions.arn]
    }
    condition {
      test     = "StringEquals"
      variable = "token.actions.githubusercontent.com:aud"
      values   = ["sts.amazonaws.com"]
    }
    condition {
      test     = "StringLike"
      variable = "token.actions.githubusercontent.com:sub"
      values = [
        "repo:cs301-itsa/project-2025-26-t2-project-2025-26t2-g1-t2:ref:refs/heads/main",
        "repo:cs301-itsa/project-2025-26-t2-project-2025-26t2-g1-t2:pull_request",
      ]
    }
  }
}

resource "aws_iam_role" "github_actions_deploy" {
  name               = "github-actions-deploy-role"
  assume_role_policy = data.aws_iam_policy_document.github_actions_assume_role.json
  description        = "Role assumed by GitHub Actions via OIDC for CI/CD deployments"
}

# Managed policy: ECR push/pull for ECS repos + ECS deploy permissions
resource "aws_iam_policy" "github_actions_ecr_ecs" {
  name        = "GitHubActionsEcrEcsDeployPolicy"
  description = "ECR push/pull for ECS services and ECS deploy permissions for GitHub Actions"
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid      = "ECRAuthToken"
        Effect   = "Allow"
        Action   = "ecr:GetAuthorizationToken"
        Resource = "*"
      },
      {
        Sid    = "ECRPushPullClientAndAccount"
        Effect = "Allow"
        Action = [
          "ecr:BatchCheckLayerAvailability",
          "ecr:CompleteLayerUpload",
          "ecr:GetDownloadUrlForLayer",
          "ecr:InitiateLayerUpload",
          "ecr:PutImage",
          "ecr:UploadLayerPart",
          "ecr:BatchGetImage",
          "ecr:DescribeImages",
          "ecr:DescribeRepositories",
        ]
        Resource = [
          "arn:aws:ecr:${var.aws_region}:${data.aws_caller_identity.current.account_id}:repository/${var.project_name}-${var.environment}-client-service",
          "arn:aws:ecr:${var.aws_region}:${data.aws_caller_identity.current.account_id}:repository/${var.project_name}-${var.environment}-account-service",
        ]
      },
      {
        Sid    = "ECSDeployPermissions"
        Effect = "Allow"
        Action = [
          "ecs:DescribeServices",
          "ecs:DescribeTaskDefinition",
          "ecs:RegisterTaskDefinition",
          "ecs:UpdateService",
          "ecs:ListServices",
          "ecs:ListTaskDefinitions",
        ]
        Resource = "*"
      },
      {
        Sid    = "PassRolesForECSTasks"
        Effect = "Allow"
        Action = "iam:PassRole"
        Resource = [
          "arn:aws:iam::${data.aws_caller_identity.current.account_id}:role/*ecs*",
          "arn:aws:iam::${data.aws_caller_identity.current.account_id}:role/*ECS*",
        ]
        Condition = {
          StringEquals = {
            "iam:PassedToService" = "ecs-tasks.amazonaws.com"
          }
        }
      },
    ]
  })
}

resource "aws_iam_role_policy_attachment" "github_actions_ecr_ecs" {
  role       = aws_iam_role.github_actions_deploy.name
  policy_arn = aws_iam_policy.github_actions_ecr_ecs.arn
}

# Inline policy: ECR push for Lambda repos
resource "aws_iam_role_policy" "github_actions_ecr_lambda" {
  name = "ecr-push-lambda-repos"
  role = aws_iam_role.github_actions_deploy.name
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid    = "ECRPushLambdaImages"
        Effect = "Allow"
        Action = [
          "ecr:BatchCheckLayerAvailability",
          "ecr:InitiateLayerUpload",
          "ecr:UploadLayerPart",
          "ecr:CompleteLayerUpload",
          "ecr:PutImage",
          "ecr:GetDownloadUrlForLayer",
          "ecr:BatchGetImage",
        ]
        Resource = [
          "arn:aws:ecr:${var.aws_region}:${data.aws_caller_identity.current.account_id}:repository/${var.project_name}-${var.environment}-user-lambda-service",
          "arn:aws:ecr:${var.aws_region}:${data.aws_caller_identity.current.account_id}:repository/${var.project_name}-${var.environment}-email-lambda-service",
        ]
      },
    ]
  })
}

# Inline policy: Lambda update-function-code
resource "aws_iam_role_policy" "github_actions_lambda_deploy" {
  name = "lambda-update-function-code"
  role = aws_iam_role.github_actions_deploy.name
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid    = "LambdaUpdateFunctionCode"
        Effect = "Allow"
        Action = ["lambda:UpdateFunctionCode"]
        Resource = [
          "arn:aws:lambda:${var.aws_region}:${data.aws_caller_identity.current.account_id}:function:${var.project_name}-${var.environment}-user",
          "arn:aws:lambda:${var.aws_region}:${data.aws_caller_identity.current.account_id}:function:${var.project_name}-${var.environment}-email",
          "arn:aws:lambda:${var.aws_region}:${data.aws_caller_identity.current.account_id}:function:${var.project_name}-${var.environment}-logging",
          "arn:aws:lambda:${var.aws_region}:${data.aws_caller_identity.current.account_id}:function:${var.project_name}-${var.environment}-audit-query",
        ]
      },
      {
        Sid    = "KMSLambdaGrantManagement"
        Effect = "Allow"
        Action = [
          "kms:CreateGrant",
          "kms:RetireGrant",
          "kms:DescribeKey",
        ]
        Resource = aws_kms_key.lambda.arn
        Condition = {
          Bool = {
            "kms:GrantIsForAWSResource" = "true"
          }
        }
      },
      {
        Sid    = "KMSLambdaEncryptDecrypt"
        Effect = "Allow"
        Action = [
          "kms:GenerateDataKey",
          "kms:GenerateDataKeyWithoutPlaintext",
          "kms:Encrypt",
          "kms:Decrypt",
        ]
        Resource = aws_kms_key.lambda.arn
      },
    ]
  })
}

# Inline policy: S3 frontend deploy + CloudFront invalidation
resource "aws_iam_role_policy" "github_actions_frontend_deploy" {
  name = "s3-frontend-deploy"
  role = aws_iam_role.github_actions_deploy.name
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid    = "S3FrontendDeploy"
        Effect = "Allow"
        Action = [
          "s3:ListBucket",
          "s3:GetObject",
          "s3:PutObject",
          "s3:DeleteObject",
        ]
        Resource = [
          "arn:aws:s3:::${var.project_name}-${var.environment}-bucket-frontend",
          "arn:aws:s3:::${var.project_name}-${var.environment}-bucket-frontend/*",
        ]
      },
      {
        Sid    = "KMSFrontendBucket"
        Effect = "Allow"
        Action = [
          "kms:GenerateDataKey",
          "kms:Decrypt",
        ]
        Resource = aws_kms_key.s3.arn
      },
      {
        Sid      = "CloudFrontInvalidation"
        Effect   = "Allow"
        Action   = ["cloudfront:CreateInvalidation"]
        Resource = "arn:aws:cloudfront::${data.aws_caller_identity.current.account_id}:distribution/${var.cloudfront_distribution_id}"
      },
    ]
  })
}

# =============================================================================
# Ops: SQS DLQ Redrive Policy
#
# Grants operators the minimum permissions to replay messages from the
# fraud_notification DLQ back to the source queue using StartMessageMoveTask.
#
# Usage — after root cause is identified and fixed:
#   aws sqs start-message-move-task \
#     --source-arn <fraud_notification_dlq_arn> \
#     --destination-arn <fraud_notification_queue_arn> \
#     --profile itsa-g1t2
#
# Attach to the IAM Identity Center permission set used by on-call engineers.
# Do NOT attach to any Lambda execution role — automated redrive risks infinite
# replay loops if the root cause is a permanent data error (e.g. missing transaction).
# =============================================================================

data "aws_iam_policy_document" "ops_sqs_dlq_redrive" {
  # StartMessageMoveTask is initiated on the DLQ (source), not the destination queue
  statement {
    sid    = "SQSMessageMoveTask"
    effect = "Allow"
    actions = [
      "sqs:StartMessageMoveTask",
      "sqs:CancelMessageMoveTask", # operator must be able to halt a task mid-flight
      "sqs:ListMessageMoveTasks",  # operator must be able to check task status
    ]
    resources = [
      "arn:aws:sqs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:${local.sqs_queue_fraud_notification_name}-dlq",
    ]
  }

  # Required to inspect both queues before and after the move task
  statement {
    sid    = "SQSInspectBothQueues"
    effect = "Allow"
    actions = [
      "sqs:GetQueueAttributes",
      "sqs:GetQueueUrl",
    ]
    resources = [
      "arn:aws:sqs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:${local.sqs_queue_fraud_notification_name}-dlq",
      "arn:aws:sqs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:${local.sqs_queue_fraud_notification_name}",
    ]
  }
}

resource "aws_iam_policy" "ops_sqs_dlq_redrive" {
  name        = "${var.project_name}-${var.environment}-policy-ops-sqs-dlq-redrive"
  description = "Allows operators to redrive fraud_notification DLQ messages via StartMessageMoveTask after root-cause investigation"
  policy      = data.aws_iam_policy_document.ops_sqs_dlq_redrive.json
}


# =============================================================================
# IAM Access Analyzer  -  External Access Analysis
#
# Continuously monitors resource-based policies (S3, IAM, KMS, Lambda, SQS)
# for unintended external access. Findings appear in the IAM console.
# Type = ACCOUNT scopes analysis to this AWS account only.
# External access analysis is free; unused access analysis is NOT enabled.
# =============================================================================

resource "aws_accessanalyzer_analyzer" "main" {
  analyzer_name = "${var.project_name}-${var.environment}-access-analyzer"
  type          = "ACCOUNT"

  tags = {
    Name      = "${var.project_name}-${var.environment}-access-analyzer"
    Component = "iam-access-analyzer"
  }
}

