# =============================================================================
# Compute Module
#
# Contains: ECR repositories, CloudWatch log groups, ECS cluster, ALB,
# target groups, listener + rules, ECS task definitions, ECS services.
#
# Architecture: Single shared ECS cluster, two services (Account + Client),
# each running primary (AZ-1a) and secondary (AZ-1b) tasks behind one ALB.
# Path-based routing: /api/v1/accounts/* → Account Service, /api/v1/clients/* → Client, /api/users/* → User Lambda.
# =============================================================================


# =============================================================================
# Module-Level Locals
#
# Recomputed from project_name + environment (same formulas as root locals.tf).
# Modules do not inherit root locals  -  must be defined locally.
# =============================================================================

locals {
  ecr_repo_account_name = "${var.project_name}-${var.environment}-account-service"
  ecr_repo_client_name  = "${var.project_name}-${var.environment}-client-service"
  ecr_repo_k6_name      = "${var.project_name}-${var.environment}-k6"
  log_group_ecs_account = "/ecs/${var.project_name}-${var.environment}-account-service"
  log_group_ecs_client  = "/ecs/${var.project_name}-${var.environment}-client-service"
  log_group_ecs_k6      = "/ecs/${var.project_name}-${var.environment}-k6"
  ecs_cluster_name      = "${var.project_name}-${var.environment}-ecs-cluster"
  alb_name              = "${var.project_name}-${var.environment}-alb"
  # Internal service-to-service base URL for GDPR cascade calls from client-service.
  # Uses ALB DNS directly so URLs are always present even when custom domain is not configured.
  gdpr_service_base_url = "http://${aws_lb.main.dns_name}"
}


# =============================================================================
# ECR Repositories
#
# One repository per service. Images are immutable  -  once a tag is pushed it
# cannot be overwritten, preventing accidental rollback-via-retag. Lifecycle
# policy trims untagged layers to bound storage costs.
# =============================================================================

# Account Service container image registry
resource "aws_ecr_repository" "account_service" {
  name                 = local.ecr_repo_account_name
  image_tag_mutability = "IMMUTABLE" # Prevents overwriting tagged images; forces new tag per deploy

  image_scanning_configuration {
    scan_on_push = true # Vulnerability scan on every push; findings visible in ECR console
  }

  encryption_configuration {
    # KMS encryption using the shared S3 CMK  -  ECR stores image layers as S3 objects under the hood;
    # reusing the S3 KMS key avoids an extra key while satisfying CKV_AWS_136 (KMS requirement).
    encryption_type = "KMS"
    kms_key         = var.kms_s3_arn
  }

  force_delete = false # Prevent accidental repo deletion when images exist

  tags = {
    Name      = local.ecr_repo_account_name
    Component = "ecr"
  }
}

# Client Service container image registry
resource "aws_ecr_repository" "client_service" {
  name                 = local.ecr_repo_client_name
  image_tag_mutability = "IMMUTABLE"

  image_scanning_configuration {
    scan_on_push = true
  }

  encryption_configuration {
    encryption_type = "KMS"
    kms_key         = var.kms_s3_arn
  }

  force_delete = false

  tags = {
    Name      = local.ecr_repo_client_name
    Component = "ecr"
  }
}


# =============================================================================
# ECR Lifecycle Policies
#
# Retains last 10 untagged image layers and expires older ones automatically.
# Tagged images (production releases) are never expired by this rule.
# =============================================================================

# Lifecycle policy for Account Service ECR repository
resource "aws_ecr_lifecycle_policy" "account_service" {
  repository = aws_ecr_repository.account_service.name

  policy = jsonencode({
    rules = [
      {
        rulePriority = 1
        description  = "Expire untagged images older than 10 count"
        selection = {
          tagStatus   = "untagged"
          countType   = "imageCountMoreThan"
          countNumber = 10
        }
        action = {
          type = "expire"
        }
      }
    ]
  })
}

# Lifecycle policy for Client Service ECR repository
resource "aws_ecr_lifecycle_policy" "client_service" {
  repository = aws_ecr_repository.client_service.name

  policy = jsonencode({
    rules = [
      {
        rulePriority = 1
        description  = "Expire untagged images older than 10 count"
        selection = {
          tagStatus   = "untagged"
          countType   = "imageCountMoreThan"
          countNumber = 10
        }
        action = {
          type = "expire"
        }
      }
    ]
  })
}

# k6 load-test container image registry
# MUTABLE tags so `latest` can be re-pushed each time the stress-test script changes.
resource "aws_ecr_repository" "k6" {
  name                 = local.ecr_repo_k6_name
  image_tag_mutability = "MUTABLE"

  image_scanning_configuration {
    scan_on_push = true
  }

  encryption_configuration {
    encryption_type = "KMS"
    kms_key         = var.kms_s3_arn
  }

  force_delete = true # Safe to delete — image is rebuilt from k6/Dockerfile on demand

  tags = {
    Name      = local.ecr_repo_k6_name
    Component = "ecr"
  }
}


# =============================================================================
# CloudWatch Log Groups
#
# Pre-created with explicit retention. ECS task definitions reference these
# log group names via awslogs driver. Without pre-creation, Fargate would
# auto-create groups with no retention policy (unbounded log accumulation).
# =============================================================================

# Log group for Account Service container stdout/stderr
resource "aws_cloudwatch_log_group" "ecs_account" {
  name              = local.log_group_ecs_account
  retention_in_days = var.ecs_log_retention_days
  kms_key_id        = var.kms_cloudwatch_arn # Encrypts log data at rest with CMK (CKV_AWS_158)

  tags = {
    Name      = local.log_group_ecs_account
    Component = "ecs-logs"
  }
}

# Log group for Client Service container stdout/stderr
resource "aws_cloudwatch_log_group" "ecs_client" {
  name              = local.log_group_ecs_client
  retention_in_days = var.ecs_log_retention_days
  kms_key_id        = var.kms_cloudwatch_arn

  tags = {
    Name      = local.log_group_ecs_client
    Component = "ecs-logs"
  }
}

# Log group for k6 load-test task stdout (k6 summary + JSON metrics)
resource "aws_cloudwatch_log_group" "ecs_k6" {
  name              = local.log_group_ecs_k6
  retention_in_days = var.ecs_log_retention_days
  kms_key_id        = var.kms_cloudwatch_arn

  tags = {
    Name      = local.log_group_ecs_k6
    Component = "ecs-logs"
  }
}


# =============================================================================
# ECS Cluster
#
# Single shared cluster for all CRM services (Account + Client). Container
# Insights enabled for service-level metrics (CPU, memory, network) visible
# in CloudWatch without custom metric instrumentation.
# =============================================================================

# Shared ECS Fargate cluster for Account and Client services
resource "aws_ecs_cluster" "main" {
  name = local.ecs_cluster_name

  setting {
    name  = "containerInsights"
    value = "enabled" # Enables per-task CPU/memory/network metrics in CloudWatch
  }

  tags = {
    Name      = local.ecs_cluster_name
    Component = "ecs"
  }
}

# Attach FARGATE capacity provider to the cluster as the sole and default provider.
# FARGATE_SPOT deliberately excluded  -  spot interruptions are incompatible with
# the HA and zero-trust requirements of the CRM system.
resource "aws_ecs_cluster_capacity_providers" "main" {
  cluster_name = aws_ecs_cluster.main.name

  capacity_providers = ["FARGATE"]

  default_capacity_provider_strategy {
    capacity_provider = "FARGATE"
    weight            = 1
  }
}


# =============================================================================
# Application Load Balancer
#
# Internet-facing ALB in public subnets. Receives traffic from CloudFront
# (Phase 9) restricted via CloudFront managed prefix list on the ALB SG.
# HTTP only for now  -  HTTPS listener with ACM certificate added in Phase 9.
# =============================================================================

# Internet-facing ALB serving as the single ingress point for ECS services
resource "aws_lb" "main" {
  name               = local.alb_name
  internal           = false # Internet-facing; CloudFront sits in front (Phase 9)
  load_balancer_type = "application"
  security_groups    = [var.sg_alb_id]
  subnets            = [var.public_subnet_1_id, var.public_subnet_2_id]

  enable_deletion_protection = var.alb_deletion_protection # Set true in prod tfvars

  # CKV_AWS_91: ALB access logs delivered to the pre-created S3 bucket in the storage module.
  # Bucket is created in storage (not monitoring) to avoid a circular dependency:
  # monitoring depends on compute for alarm dimensions; compute cannot depend on monitoring.
  access_logs {
    bucket  = var.alb_logs_bucket_name
    prefix  = "alb"
    enabled = true
  }

  tags = {
    Name      = local.alb_name
    Component = "alb"
  }
}


# =============================================================================
# ALB Target Groups
#
# One target group per service. target_type = "ip" is required for Fargate
# awsvpc networking  -  tasks register their ENI IP directly (not the host EC2 IP).
# Names are abbreviated to stay within the 32-character AWS limit.
# =============================================================================

# Target group for Account Service tasks  -  all primary + secondary tasks share one TG
resource "aws_lb_target_group" "account" {
  name        = "${var.project_name}-${var.environment}-tg-acct"
  port        = var.app_port
  protocol    = "HTTP"
  target_type = "ip" # Required for Fargate awsvpc  -  tasks register ENI IPs
  vpc_id      = var.vpc_id

  health_check {
    path                = var.health_check_path
    protocol            = "HTTP"
    matcher             = "200"
    interval            = 30
    timeout             = 5
    healthy_threshold   = 3
    unhealthy_threshold = 3
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-tg-acct"
    Component = "alb"
  }
}

# Target group for Client Service tasks  -  all primary + secondary tasks share one TG
resource "aws_lb_target_group" "client" {
  name        = "${var.project_name}-${var.environment}-tg-clnt"
  port        = var.app_port
  protocol    = "HTTP"
  target_type = "ip"
  vpc_id      = var.vpc_id

  health_check {
    path                = "/actuator/health/liveness"
    protocol            = "HTTP"
    matcher             = "200"
    interval            = 30
    timeout             = 10
    healthy_threshold   = 3
    unhealthy_threshold = 3
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-tg-clnt"
    Component = "alb"
  }
}


# =============================================================================
# ALB Listener  -  HTTP
#
# HTTP:80 listener with a default 404 fixed response. All valid traffic is
# matched by path-based rules below. HTTPS listener (port 443 with ACM cert)
# will replace this as the primary listener in Phase 9 when CloudFront and
# Route 53 are configured. This listener will then become a redirect to HTTPS.
# =============================================================================

# HTTP listener  -  default action returns 404 for unmatched paths
resource "aws_lb_listener" "http" {
  load_balancer_arn = aws_lb.main.arn
  port              = 80
  protocol          = "HTTP"

  # When no domain configured: return 404 for all unmatched paths
  # When domain configured: redirect all HTTP traffic to HTTPS (301 permanent)
  dynamic "default_action" {
    for_each = var.domain_name == "" ? [1] : []
    content {
      type = "fixed-response"
      fixed_response {
        content_type = "text/plain"
        message_body = "Not Found"
        status_code  = "404"
      }
    }
  }

  dynamic "default_action" {
    for_each = var.domain_name != "" ? [1] : []
    content {
      type = "redirect"
      redirect {
        port        = "443"
        protocol    = "HTTPS"
        status_code = "HTTP_301"
      }
    }
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-alb-http-listener"
    Component = "alb"
  }
}

# HTTPS listener  -  created only when a custom domain + ACM cert are provided.
# Uses TLS 1.3-preferred policy (also supports TLS 1.2). Default action returns
# 404 for unmatched paths; path-based rules below route to correct targets.
resource "aws_lb_listener" "https" {
  count             = var.domain_name != "" ? 1 : 0
  load_balancer_arn = aws_lb.main.arn
  port              = 443
  protocol          = "HTTPS"
  ssl_policy        = "ELBSecurityPolicy-TLS13-1-2-2021-06"
  certificate_arn   = var.acm_cert_alb_arn

  default_action {
    type = "fixed-response"
    fixed_response {
      content_type = "text/plain"
      message_body = "Not Found"
      status_code  = "404"
    }
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-alb-https-listener"
    Component = "alb"
  }
}


# =============================================================================
# ALB Listener Rules  -  Path-Based Routing
#
# Routes API traffic to the correct service target group by path prefix.
# Priority ordering: Account (100) evaluated before Client (200).
# Any path not matching either rule falls through to the listener default (404).
# =============================================================================

# Route /api/v1/accounts and /api/v1/accounts/* to Account Service (POST create uses exact /api/v1/accounts)
# HTTP listener rule
# (renamed from aws_lb_listener_rule.account; requires terraform state mv before apply)
resource "aws_lb_listener_rule" "account_http" {
  listener_arn = aws_lb_listener.http.arn
  priority     = 100

  condition {
    path_pattern {
      values = ["/api/v1/accounts", "/api/v1/accounts/*"]
    }
  }

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.account.arn
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-alb-rule-account-http"
    Component = "alb"
  }
}

# Route /api/v1/accounts and /api/v1/accounts/* to Account Service — HTTPS listener (when domain configured)
resource "aws_lb_listener_rule" "account_https" {
  count        = var.domain_name != "" ? 1 : 0
  listener_arn = aws_lb_listener.https[0].arn
  priority     = 100

  condition {
    path_pattern {
      values = ["/api/v1/accounts", "/api/v1/accounts/*"]
    }
  }

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.account.arn
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-alb-rule-account-https"
    Component = "alb"
  }
}

# Route /api/v1/clients/*/verify to Verification Lambda  -  HTTP listener rule (priority 150, before /api/v1/clients/*)
resource "aws_lb_listener_rule" "verification_http" {
  listener_arn = aws_lb_listener.http.arn
  priority     = 150

  condition {
    path_pattern {
      values = ["/api/v1/clients/*/verify"]
    }
  }

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.verification_lambda.arn
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-alb-rule-verification-http"
    Component = "alb"
  }
}

# Route /api/v1/clients/*/verify to Verification Lambda  -  HTTPS listener rule (when domain configured)
resource "aws_lb_listener_rule" "verification_https" {
  count        = var.domain_name != "" ? 1 : 0
  listener_arn = aws_lb_listener.https[0].arn
  priority     = 150

  condition {
    path_pattern {
      values = ["/api/v1/clients/*/verify"]
    }
  }

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.verification_lambda.arn
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-alb-rule-verification-https"
    Component = "alb"
  }
}

# Route /api/v1/clients and /api/v1/clients/* to Client Service  -  HTTP listener rule (priority 200, after verification at 150 and audit activity at 175)
resource "aws_lb_listener_rule" "client_http" {
  listener_arn = aws_lb_listener.http.arn
  priority     = 200

  condition {
    path_pattern {
      values = ["/api/v1/clients", "/api/v1/clients/*"]
    }
  }

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.client.arn
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-alb-rule-client-http"
    Component = "alb"
  }
}

# Route /api/v1/clients and /api/v1/clients/* to Client Service  -  HTTPS listener rule (when domain configured)
resource "aws_lb_listener_rule" "client_https" {
  count        = var.domain_name != "" ? 1 : 0
  listener_arn = aws_lb_listener.https[0].arn
  priority     = 200

  condition {
    path_pattern {
      values = ["/api/v1/clients", "/api/v1/clients/*"]
    }
  }

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.client.arn
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-alb-rule-client-https"
    Component = "alb"
  }
}

# Route /api/v1/admin/* to Client Service  -  HTTP listener rule (priority 210)
resource "aws_lb_listener_rule" "client_admin_http" {
  listener_arn = aws_lb_listener.http.arn
  priority     = 210

  condition {
    path_pattern {
      values = ["/api/v1/admin", "/api/v1/admin/*"]
    }
  }

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.client.arn
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-alb-rule-client-admin-http"
    Component = "alb"
  }
}

# Route /api/v1/admin/* to Client Service  -  HTTPS listener rule (when domain configured)
resource "aws_lb_listener_rule" "client_admin_https" {
  count        = var.domain_name != "" ? 1 : 0
  listener_arn = aws_lb_listener.https[0].arn
  priority     = 210

  condition {
    path_pattern {
      values = ["/api/v1/admin", "/api/v1/admin/*"]
    }
  }

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.client.arn
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-alb-rule-client-admin-https"
    Component = "alb"
  }
}

# Route /api/v1/monitoring/* to Client Service  -  HTTP listener rule (priority 220)
resource "aws_lb_listener_rule" "client_monitoring_http" {
  listener_arn = aws_lb_listener.http.arn
  priority     = 220

  condition {
    path_pattern {
      values = ["/api/v1/monitoring", "/api/v1/monitoring/*"]
    }
  }

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.client.arn
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-alb-rule-client-monitoring-http"
    Component = "alb"
  }
}

# Route /api/v1/monitoring/* to Client Service  -  HTTPS listener rule (when domain configured)
resource "aws_lb_listener_rule" "client_monitoring_https" {
  count        = var.domain_name != "" ? 1 : 0
  listener_arn = aws_lb_listener.https[0].arn
  priority     = 220

  condition {
    path_pattern {
      values = ["/api/v1/monitoring", "/api/v1/monitoring/*"]
    }
  }

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.client.arn
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-alb-rule-client-monitoring-https"
    Component = "alb"
  }
}

# Route /api/users and /api/users/* traffic to User Lambda  -  HTTP listener rule (priority 300)
resource "aws_lb_listener_rule" "user_http" {
  listener_arn = aws_lb_listener.http.arn
  priority     = 300

  condition {
    path_pattern {
      values = ["/api/v1/users", "/api/v1/users/*"]
    }
  }

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.user_lambda.arn
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-alb-rule-user-http"
    Component = "alb"
  }
}

# Route /api/users and /api/users/* traffic to User Lambda  -  HTTPS listener rule (when domain configured)
resource "aws_lb_listener_rule" "user_https" {
  count        = var.domain_name != "" ? 1 : 0
  listener_arn = aws_lb_listener.https[0].arn
  priority     = 300

  condition {
    path_pattern {
      values = ["/api/v1/users", "/api/v1/users/*"]
    }
  }

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.user_lambda.arn
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-alb-rule-user-https"
    Component = "alb"
  }
}


# =============================================================================
# ALB Lambda Target Groups  -  Phase 9
#
# Lambda target groups route ALB requests directly to Lambda functions without
# going through ECS. target_type = "lambda" means no vpc_id, port, or protocol
# are needed. Each Lambda must grant the ALB (via aws_lambda_permission) the
# right to invoke it, scoped to the specific target group ARN.
#
# Target group name limits: 32 characters
#   verification: ${project}-${env}-tg-vrfy (31 chars max for itsa-testing-setup-dev)
#   user:         ${project}-${env}-tg-user (30 chars max for itsa-testing-setup-dev)
# =============================================================================

# Lambda target group for Verification Lambda  -  handles /api/clients/*/verify
resource "aws_lb_target_group" "verification_lambda" {
  name        = "${var.project_name}-${var.environment}-tg-vrfy"
  target_type = "lambda" # No vpc_id/port/protocol for Lambda targets

  tags = {
    Name      = "${var.project_name}-${var.environment}-tg-vrfy"
    Component = "alb"
  }
}

# Register Verification Lambda as the target (by ARN, not IP)
resource "aws_lb_target_group_attachment" "verification" {
  target_group_arn = aws_lb_target_group.verification_lambda.arn
  target_id        = var.lambda_verification_arn
  depends_on       = [aws_lambda_permission.alb_invoke_verification]
}

# Grant ALB permission to invoke Verification Lambda.
# source_arn scopes to the specific target group ARN  -  prevents other ALBs or
# target groups from invoking this Lambda without explicit permission.
resource "aws_lambda_permission" "alb_invoke_verification" {
  statement_id  = "AllowALBInvokeVerification"
  action        = "lambda:InvokeFunction"
  function_name = var.lambda_verification_arn
  principal     = "elasticloadbalancing.amazonaws.com"
  source_arn    = aws_lb_target_group.verification_lambda.arn
}

# Lambda target group for User Lambda  -  handles /api/users/*
resource "aws_lb_target_group" "user_lambda" {
  name        = "${var.project_name}-${var.environment}-tg-user"
  target_type = "lambda"

  tags = {
    Name      = "${var.project_name}-${var.environment}-tg-user"
    Component = "alb"
  }
}

# Register User Lambda as the target
resource "aws_lb_target_group_attachment" "user" {
  target_group_arn = aws_lb_target_group.user_lambda.arn
  target_id        = var.lambda_user_arn
  depends_on       = [aws_lambda_permission.alb_invoke_user]
}

# Grant ALB permission to invoke User Lambda
resource "aws_lambda_permission" "alb_invoke_user" {
  statement_id  = "AllowALBInvokeUser"
  action        = "lambda:InvokeFunction"
  function_name = var.lambda_user_arn
  principal     = "elasticloadbalancing.amazonaws.com"
  source_arn    = aws_lb_target_group.user_lambda.arn
}

# Lambda target group for Transaction Query Lambda  -  handles /api/transactions/*
resource "aws_lb_target_group" "transaction_query_lambda" {
  name        = "${var.project_name}-${var.environment}-tg-txn"
  target_type = "lambda"

  tags = {
    Name      = "${var.project_name}-${var.environment}-tg-txn"
    Component = "alb"
  }
}

resource "aws_lb_target_group_attachment" "transaction_query" {
  target_group_arn = aws_lb_target_group.transaction_query_lambda.arn
  target_id        = var.lambda_transaction_query_arn
  depends_on       = [aws_lambda_permission.alb_invoke_transaction_query]
}

resource "aws_lambda_permission" "alb_invoke_transaction_query" {
  statement_id  = "AllowALBInvokeTransactionQuery"
  action        = "lambda:InvokeFunction"
  function_name = var.lambda_transaction_query_arn
  principal     = "elasticloadbalancing.amazonaws.com"
  source_arn    = aws_lb_target_group.transaction_query_lambda.arn
}

# Lambda target group for Audit Query Lambda  -  handles /api/v1/logs/* and /api/v1/clients/*/activity
resource "aws_lb_target_group" "audit_query_lambda" {
  name        = "${var.project_name}-${var.environment}-tg-log"
  target_type = "lambda"

  tags = {
    Name      = "${var.project_name}-${var.environment}-tg-log"
    Component = "alb"
  }
}

resource "aws_lb_target_group_attachment" "audit_query" {
  target_group_arn = aws_lb_target_group.audit_query_lambda.arn
  target_id        = var.lambda_audit_query_arn
  depends_on       = [aws_lambda_permission.alb_invoke_audit_query]
}

resource "aws_lambda_permission" "alb_invoke_audit_query" {
  statement_id  = "AllowALBInvokeAuditQuery"
  action        = "lambda:InvokeFunction"
  function_name = var.lambda_audit_query_arn
  principal     = "elasticloadbalancing.amazonaws.com"
  source_arn    = aws_lb_target_group.audit_query_lambda.arn
}

# Route /api/transactions and /api/transactions/* to Transaction Query Lambda  -  HTTP (priority 250)
resource "aws_lb_listener_rule" "transaction_http" {
  listener_arn = aws_lb_listener.http.arn
  priority     = 250

  condition {
    path_pattern {
      values = [
        "/api/v1/transactions",
        "/api/v1/transactions/*",
        "/api/v1/fraud",
        "/api/v1/fraud/*",
      ]
    }
  }

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.transaction_query_lambda.arn
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-alb-rule-transaction-http"
    Component = "alb"
  }
}

# Route /api/transactions and /api/transactions/* to Transaction Query Lambda  -  HTTPS (when domain configured)
resource "aws_lb_listener_rule" "transaction_https" {
  count        = var.domain_name != "" ? 1 : 0
  listener_arn = aws_lb_listener.https[0].arn
  priority     = 250

  condition {
    path_pattern {
      values = [
        "/api/v1/transactions",
        "/api/v1/transactions/*",
        "/api/v1/fraud",
        "/api/v1/fraud/*",
      ]
    }
  }

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.transaction_query_lambda.arn
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-alb-rule-transaction-https"
    Component = "alb"
  }
}

resource "aws_lb_listener_rule" "audit_logs_http" {
  listener_arn = aws_lb_listener.http.arn
  priority     = 260

  condition {
    path_pattern {
      values = ["/api/v1/logs", "/api/v1/logs/*"]
    }
  }

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.audit_query_lambda.arn
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-alb-rule-audit-logs-http"
    Component = "alb"
  }
}

# Priority 175 (not 265): ALB evaluates lower numbers first; /api/v1/clients/* can overlap longer paths, so activity must precede the client catch-all (200).
resource "aws_lb_listener_rule" "audit_client_activity_http" {
  listener_arn = aws_lb_listener.http.arn
  priority     = 175

  condition {
    path_pattern {
      values = ["/api/v1/clients/*/activity"]
    }
  }

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.audit_query_lambda.arn
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-alb-rule-audit-client-activity-http"
    Component = "alb"
  }
}

resource "aws_lb_listener_rule" "audit_logs_https" {
  count        = var.domain_name != "" ? 1 : 0
  listener_arn = aws_lb_listener.https[0].arn
  priority     = 260

  condition {
    path_pattern {
      values = ["/api/v1/logs", "/api/v1/logs/*"]
    }
  }

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.audit_query_lambda.arn
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-alb-rule-audit-logs-https"
    Component = "alb"
  }
}

resource "aws_lb_listener_rule" "audit_client_activity_https" {
  count        = var.domain_name != "" ? 1 : 0
  listener_arn = aws_lb_listener.https[0].arn
  priority     = 175

  condition {
    path_pattern {
      values = ["/api/v1/clients/*/activity"]
    }
  }

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.audit_query_lambda.arn
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-alb-rule-audit-client-activity-https"
    Component = "alb"
  }
}


# =============================================================================
# ECS Task Definitions
#
# Fargate task definitions are immutable  -  each apply creates a new revision.
# Environment variables carry non-sensitive config; Secrets Manager ARNs supply
# sensitive values via the `secrets` block (injected at container start by the
# ECS agent, never exposed in task definition JSON in plaintext).
#
# SQS_QUEUE_LOGGING_URL is a Phase 8 placeholder  -  left empty so containers
# can start now; the application must handle an empty value gracefully.
# =============================================================================

# Account Service task definition  -  DynamoDB + Redis, no RDS access
resource "aws_ecs_task_definition" "account" {
  family                   = "${var.project_name}-${var.environment}-account-service"
  requires_compatibilities = ["FARGATE"]
  network_mode             = "awsvpc" # Required for Fargate; each task gets its own ENI
  cpu                      = tostring(var.ecs_task_cpu)
  memory                   = tostring(var.ecs_task_memory)
  execution_role_arn       = var.iam_role_ecs_account_execution_arn # ECR pull + Secrets Manager inject
  task_role_arn            = var.iam_role_ecs_account_task_arn      # DynamoDB + SQS permissions at runtime

  container_definitions = jsonencode([
    {
      name      = "account-service"
      image     = var.container_image_account
      essential = true

      portMappings = [
        {
          containerPort = var.app_port
          protocol      = "tcp"
        }
      ]

      # Non-sensitive configuration injected as environment variables
      environment = [
        { name = "ENVIRONMENT", value = var.environment },
        { name = "AWS_REGION", value = var.aws_region },
        { name = "APP_PORT", value = tostring(var.app_port) },
        { name = "DYNAMODB_TABLE_ACCOUNTS", value = var.dynamodb_table_accounts_name },
        { name = "DYNAMODB_TABLE_TRANSACTIONS", value = var.dynamodb_table_transactions_name },
        # Redis — names match account-service application.yml expectations
        { name = "REDIS_HOST", value = var.elasticache_account_endpoint },
        { name = "REDIS_PORT", value = tostring(var.elasticache_account_port) },
        { name = "REDIS_SSL", value = "true" },
        # SQS Logging queue URL — name matches application.yml LOG_SQS_QUEUE_URL
        { name = "LOG_SQS_QUEUE_URL", value = var.sqs_queue_logging_url },
        # Cognito — constructed from user pool ID so account-service can validate JWT tokens
        { name = "COGNITO_ISSUER_URI", value = "https://cognito-idp.${var.aws_region}.amazonaws.com/${var.cognito_user_pool_id}" },
        { name = "COGNITO_JWKS_URI", value = "https://cognito-idp.${var.aws_region}.amazonaws.com/${var.cognito_user_pool_id}/.well-known/jwks.json" },
        { name = "COGNITO_AUDIENCE", value = var.cognito_client_id },
        # Same as client-service: browser Origin must be listed or CORS returns 403 for SPA calls
        { name = "CORS_ALLOWED_ORIGINS", value = var.cors_allowed_origins }
      ]

      # Sensitive values fetched from Secrets Manager at container start by ECS agent
      secrets = [
        # Name matches application.yml REDIS_PASSWORD expectation
        { name = "REDIS_PASSWORD", valueFrom = var.secret_redis_account_auth_arn }
      ]

      logConfiguration = {
        logDriver = "awslogs"
        options = {
          "awslogs-group"         = local.log_group_ecs_account
          "awslogs-region"        = var.aws_region
          "awslogs-stream-prefix" = "ecs"
        }
      }
    }
  ])

  tags = {
    Name      = "${var.project_name}-${var.environment}-account-service"
    Component = "ecs-task"
  }
}

# Client Service task definition  -  RDS + Redis, no DynamoDB access
resource "aws_ecs_task_definition" "client" {
  family                   = "${var.project_name}-${var.environment}-client-service"
  requires_compatibilities = ["FARGATE"]
  network_mode             = "awsvpc"
  cpu                      = tostring(var.ecs_task_cpu)
  memory                   = tostring(var.ecs_task_memory)
  execution_role_arn       = var.iam_role_ecs_client_execution_arn # ECR pull + Secrets Manager inject
  task_role_arn            = var.iam_role_ecs_client_task_arn      # SQS permissions at runtime

  container_definitions = jsonencode([
    {
      name      = "client-service"
      image     = var.container_image_client
      essential = true

      portMappings = [
        {
          containerPort = var.app_port
          protocol      = "tcp"
        }
      ]

      environment = concat(
        [
          { name = "ENVIRONMENT", value = var.environment },
          { name = "AWS_REGION", value = var.aws_region },
          { name = "APP_PORT", value = tostring(var.app_port) },
          # Redis — names match client-service application.yml expectations
          { name = "REDIS_HOST", value = var.elasticache_client_endpoint },
          { name = "REDIS_PORT", value = tostring(var.elasticache_client_port) },
          { name = "REDIS_SSL", value = "true" },
          # SQS Logging queue URL — name matches application.yml LOG_SQS_QUEUE_URL
          { name = "LOG_SQS_QUEUE_URL", value = var.sqs_queue_logging_url },
          # SQS Email Notifications queue URL — name matches application.yml EMAIL_SQS_QUEUE_URL
          { name = "EMAIL_SQS_QUEUE_URL", value = var.sqs_queue_email_notifications_url },
          # SQS Client-Agent Reassignment queue URL — client-service reads this to trigger client redistribution
          { name = "REASSIGNMENT_SQS_QUEUE_URL", value = var.sqs_queue_reassignment_url },
          # Cognito — constructed from user pool ID so client-service can validate JWT tokens
          { name = "COGNITO_ISSUER_URI", value = "https://cognito-idp.${var.aws_region}.amazonaws.com/${var.cognito_user_pool_id}" },
          { name = "COGNITO_JWKS_URI", value = "https://cognito-idp.${var.aws_region}.amazonaws.com/${var.cognito_user_pool_id}/.well-known/jwks.json" },
          { name = "CORS_ALLOWED_ORIGINS", value = var.cors_allowed_origins },
          { name = "ACCOUNT_SERVICE_URL", value = local.gdpr_service_base_url },
          { name = "TRANSACTION_SERVICE_URL", value = local.gdpr_service_base_url },
          { name = "AUDIT_SERVICE_URL", value = local.gdpr_service_base_url },
          { name = "GDPR_ALERT_EMAIL", value = var.gdpr_alert_email },
          { name = "SPRING_PROFILES_ACTIVE", value = "prod" },
        ],
        # Only inject RDS env vars when cluster exists (null when create_rds_cluster = false)
        var.rds_cluster_endpoint != null ? [
          # DB_URL constructed as a full JDBC URL — matches application.yml ${DB_URL} expectation
          { name = "DB_URL", value = "jdbc:postgresql://${var.rds_cluster_endpoint}:${var.rds_cluster_port}/${var.rds_database_name}" },
          # DB_USERNAME/DB_PASSWORD match application.yml ${DB_USERNAME}/${DB_PASSWORD} expectations
          { name = "DB_USERNAME", value = var.rds_master_username },
        ] : []
      )

      # RDS password and Redis AUTH token fetched from Secrets Manager at container start
      secrets = [
        # Names match application.yml ${DB_PASSWORD} and ${REDIS_PASSWORD} expectations
        { name = "DB_PASSWORD", valueFrom = var.secret_rds_master_password_arn },
        { name = "REDIS_PASSWORD", valueFrom = var.secret_redis_client_auth_arn }
      ]

      logConfiguration = {
        logDriver = "awslogs"
        options = {
          "awslogs-group"         = local.log_group_ecs_client
          "awslogs-region"        = var.aws_region
          "awslogs-stream-prefix" = "ecs"
        }
      }
    }
  ])

  tags = {
    Name      = "${var.project_name}-${var.environment}-client-service"
    Component = "ecs-task"
  }

  lifecycle {
    ignore_changes = [container_definitions] # image tag managed by CI/CD; Terraform must not replace the task definition after every deploy
  }
}


# =============================================================================
# ECS Services
#
# Four services: primary + secondary for each of Account and Client.
# Primary tasks run in AZ-1a (private_app_subnet_1); secondary in AZ-1b
# (private_app_subnet_2). Both primary and secondary register into the same
# target group per service  -  the ALB distributes requests across all healthy
# tasks regardless of AZ.
#
# desired_count = 0 so services start stopped after every terraform apply.
# Scale up manually via CLI when ready to test. lifecycle ignore_changes
# prevents Terraform from resetting desired_count after autoscaling or manual changes.
#
# depends_on = [aws_lb_listener.http] ensures the listener and its default
# action exist before ECS attempts to register targets. Without this, the
# service may fail to stabilize during first apply.
# =============================================================================

# Account Service  -  primary task in AZ-1a
resource "aws_ecs_service" "account_primary" {
  name                              = "${var.project_name}-${var.environment}-account-primary"
  cluster                           = aws_ecs_cluster.main.id
  task_definition                   = aws_ecs_task_definition.account.arn
  desired_count                     = 0
  launch_type                       = "FARGATE"
  force_new_deployment              = false # CI/CD pipeline handles task replacement via update-service; enabling this would restart tasks on every terraform apply
  health_check_grace_period_seconds = 240

  network_configuration {
    subnets          = [var.private_app_subnet_1_id] # AZ-1a only
    security_groups  = [var.sg_ecs_account_primary_id]
    assign_public_ip = false # Tasks in private subnets reach internet via NAT Gateway
  }

  load_balancer {
    target_group_arn = aws_lb_target_group.account.arn
    container_name   = "account-service"
    container_port   = var.app_port
  }

  depends_on = [aws_lb_listener.http, aws_lb_listener.https] # HTTP always; HTTPS when domain configured

  lifecycle {
    ignore_changes = [desired_count, task_definition] # task_definition controlled by CI/CD pipeline
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-account-primary"
    Component = "ecs-service"
  }
}

# Account Service  -  secondary task in AZ-1b for HA
resource "aws_ecs_service" "account_secondary" {
  name                              = "${var.project_name}-${var.environment}-account-secondary"
  cluster                           = aws_ecs_cluster.main.id
  task_definition                   = aws_ecs_task_definition.account.arn
  desired_count                     = 0
  launch_type                       = "FARGATE"
  force_new_deployment              = false # CI/CD pipeline handles task replacement via update-service; enabling this would restart tasks on every terraform apply
  health_check_grace_period_seconds = 240

  network_configuration {
    subnets          = [var.private_app_subnet_2_id] # AZ-1b only
    security_groups  = [var.sg_ecs_account_secondary_id]
    assign_public_ip = false
  }

  load_balancer {
    target_group_arn = aws_lb_target_group.account.arn
    container_name   = "account-service"
    container_port   = var.app_port
  }

  depends_on = [aws_lb_listener.http, aws_lb_listener.https]

  lifecycle {
    ignore_changes = [desired_count, task_definition] # task_definition controlled by CI/CD pipeline
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-account-secondary"
    Component = "ecs-service"
  }
}

# Client Service  -  primary task in AZ-1a
resource "aws_ecs_service" "client_primary" {
  name                              = "${var.project_name}-${var.environment}-client-primary"
  cluster                           = aws_ecs_cluster.main.id
  task_definition                   = aws_ecs_task_definition.client.arn
  desired_count                     = 0
  launch_type                       = "FARGATE"
  force_new_deployment              = false # CI/CD pipeline handles task replacement via update-service; enabling this would restart tasks on every terraform apply
  health_check_grace_period_seconds = 240   # App takes ~130s to start; 240s = 130s startup + 90s for 3 health checks to pass

  network_configuration {
    subnets          = [var.private_app_subnet_1_id] # AZ-1a only
    security_groups  = [var.sg_ecs_client_primary_id]
    assign_public_ip = false
  }

  load_balancer {
    target_group_arn = aws_lb_target_group.client.arn
    container_name   = "client-service"
    container_port   = var.app_port
  }

  depends_on = [aws_lb_listener.http, aws_lb_listener.https]

  lifecycle {
    ignore_changes = [desired_count, task_definition] # task_definition managed by CI/CD; Terraform must not revert to its own revision
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-client-primary"
    Component = "ecs-service"
  }
}

# Client Service  -  secondary task in AZ-1b for HA
resource "aws_ecs_service" "client_secondary" {
  name                              = "${var.project_name}-${var.environment}-client-secondary"
  cluster                           = aws_ecs_cluster.main.id
  task_definition                   = aws_ecs_task_definition.client.arn
  desired_count                     = 0
  launch_type                       = "FARGATE"
  force_new_deployment              = false # CI/CD pipeline handles task replacement via update-service; enabling this would restart tasks on every terraform apply
  health_check_grace_period_seconds = 240   # App takes ~130s to start; 240s = 130s startup + 90s for 3 health checks to pass

  network_configuration {
    subnets          = [var.private_app_subnet_2_id] # AZ-1b only
    security_groups  = [var.sg_ecs_client_secondary_id]
    assign_public_ip = false
  }

  load_balancer {
    target_group_arn = aws_lb_target_group.client.arn
    container_name   = "client-service"
    container_port   = var.app_port
  }

  depends_on = [aws_lb_listener.http, aws_lb_listener.https]

  lifecycle {
    ignore_changes = [desired_count, task_definition] # task_definition managed by CI/CD; Terraform must not revert to its own revision
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-client-secondary"
    Component = "ecs-service"
  }
}


# =============================================================================
# ECS Application Auto Scaling  -  Phase 10
#
# Adds target-tracking scaling policies (CPU 60% target) to all 4 ECS services.
# Each service scales independently between ecs_min_capacity and ecs_max_capacity.
# Target-tracking is preferred over step scaling for ECS because AWS manages the
# scale-out and scale-in thresholds automatically.
#
# scale_in_cooldown = 300s: wait 5 min before scaling in after a spike subsides,
# preventing flapping when load oscillates around the threshold.
# scale_out_cooldown = 60s: scale out quickly (1 min) to absorb sudden load.
#
# resource_id format must be "service/<cluster-name>/<service-name>" exactly  - 
# any deviation causes silent scaling failure without a Terraform error.
# =============================================================================

# --- Account Service Primary (AZ-1a) ---

resource "aws_appautoscaling_target" "account_primary" {
  count              = var.enable_autoscaling ? 1 : 0
  max_capacity       = var.ecs_max_capacity
  min_capacity       = var.ecs_min_capacity
  resource_id        = "service/${aws_ecs_cluster.main.name}/${aws_ecs_service.account_primary.name}"
  scalable_dimension = "ecs:service:DesiredCount"
  service_namespace  = "ecs"
  depends_on         = [aws_ecs_service.account_primary]
}

resource "aws_appautoscaling_policy" "account_primary_cpu" {
  count              = var.enable_autoscaling ? 1 : 0
  name               = "${var.project_name}-${var.environment}-asp-account-primary"
  policy_type        = "TargetTrackingScaling"
  resource_id        = aws_appautoscaling_target.account_primary[0].resource_id
  scalable_dimension = aws_appautoscaling_target.account_primary[0].scalable_dimension
  service_namespace  = aws_appautoscaling_target.account_primary[0].service_namespace

  target_tracking_scaling_policy_configuration {
    predefined_metric_specification {
      predefined_metric_type = "ECSServiceAverageCPUUtilization"
    }
    target_value       = 60.0
    scale_in_cooldown  = 300
    scale_out_cooldown = 60
  }
}

# --- Account Service Secondary (AZ-1b) ---

resource "aws_appautoscaling_target" "account_secondary" {
  count              = var.enable_autoscaling ? 1 : 0
  max_capacity       = var.ecs_max_capacity
  min_capacity       = var.ecs_min_capacity
  resource_id        = "service/${aws_ecs_cluster.main.name}/${aws_ecs_service.account_secondary.name}"
  scalable_dimension = "ecs:service:DesiredCount"
  service_namespace  = "ecs"
  depends_on         = [aws_ecs_service.account_secondary]
}

resource "aws_appautoscaling_policy" "account_secondary_cpu" {
  count              = var.enable_autoscaling ? 1 : 0
  name               = "${var.project_name}-${var.environment}-asp-account-secondary"
  policy_type        = "TargetTrackingScaling"
  resource_id        = aws_appautoscaling_target.account_secondary[0].resource_id
  scalable_dimension = aws_appautoscaling_target.account_secondary[0].scalable_dimension
  service_namespace  = aws_appautoscaling_target.account_secondary[0].service_namespace

  target_tracking_scaling_policy_configuration {
    predefined_metric_specification {
      predefined_metric_type = "ECSServiceAverageCPUUtilization"
    }
    target_value       = 60.0
    scale_in_cooldown  = 300
    scale_out_cooldown = 60
  }
}

# --- Client Service Primary (AZ-1a) ---

resource "aws_appautoscaling_target" "client_primary" {
  count              = var.enable_autoscaling ? 1 : 0
  max_capacity       = var.ecs_max_capacity
  min_capacity       = var.ecs_min_capacity
  resource_id        = "service/${aws_ecs_cluster.main.name}/${aws_ecs_service.client_primary.name}"
  scalable_dimension = "ecs:service:DesiredCount"
  service_namespace  = "ecs"
  depends_on         = [aws_ecs_service.client_primary]
}

resource "aws_appautoscaling_policy" "client_primary_cpu" {
  count              = var.enable_autoscaling ? 1 : 0
  name               = "${var.project_name}-${var.environment}-asp-client-primary"
  policy_type        = "TargetTrackingScaling"
  resource_id        = aws_appautoscaling_target.client_primary[0].resource_id
  scalable_dimension = aws_appautoscaling_target.client_primary[0].scalable_dimension
  service_namespace  = aws_appautoscaling_target.client_primary[0].service_namespace

  target_tracking_scaling_policy_configuration {
    predefined_metric_specification {
      predefined_metric_type = "ECSServiceAverageCPUUtilization"
    }
    target_value       = 60.0
    scale_in_cooldown  = 300
    scale_out_cooldown = 60
  }
}

# --- Client Service Secondary (AZ-1b) ---

resource "aws_appautoscaling_target" "client_secondary" {
  count              = var.enable_autoscaling ? 1 : 0
  max_capacity       = var.ecs_max_capacity
  min_capacity       = var.ecs_min_capacity
  resource_id        = "service/${aws_ecs_cluster.main.name}/${aws_ecs_service.client_secondary.name}"
  scalable_dimension = "ecs:service:DesiredCount"
  service_namespace  = "ecs"
  depends_on         = [aws_ecs_service.client_secondary]
}

resource "aws_appautoscaling_policy" "client_secondary_cpu" {
  count              = var.enable_autoscaling ? 1 : 0
  name               = "${var.project_name}-${var.environment}-asp-client-secondary"
  policy_type        = "TargetTrackingScaling"
  resource_id        = aws_appautoscaling_target.client_secondary[0].resource_id
  scalable_dimension = aws_appautoscaling_target.client_secondary[0].scalable_dimension
  service_namespace  = aws_appautoscaling_target.client_secondary[0].service_namespace

  target_tracking_scaling_policy_configuration {
    predefined_metric_specification {
      predefined_metric_type = "ECSServiceAverageCPUUtilization"
    }
    target_value       = 60.0
    scale_in_cooldown  = 300
    scale_out_cooldown = 60
  }
}

# =============================================================================
# k6 Load-Test ECS Task Definition
#
# One-shot Fargate task — no ECS Service. Launched on demand with:
#   aws ecs run-task --task-definition <family> --launch-type FARGATE ...
#
# The k6 script is baked into a custom Docker image (k6/Dockerfile) pushed to
# the ECR repo above. Metrics are written as JSON to stdout and captured by
# CloudWatch Logs (awslogs driver).
#
# CPU/Memory: 2 vCPU / 4 GB — sufficient for 100 concurrent VUs.
# Execution role: reuses the client execution role (ECR pull + CloudWatch Logs).
# =============================================================================

resource "aws_ecs_task_definition" "k6" {
  family                   = "${var.project_name}-${var.environment}-k6"
  requires_compatibilities = ["FARGATE"]
  network_mode             = "awsvpc"
  cpu                      = "2048"
  memory                   = "4096"
  execution_role_arn       = var.iam_role_ecs_client_execution_arn

  container_definitions = jsonencode([
    {
      name      = "k6"
      image     = var.k6_container_image
      essential = true

      command = [
        "run",
        "-o", "experimental-prometheus-rw",
        "--tag", "testid=client-api-stress-test",
        "/scripts/stress-test.js"
      ]

      environment = [
        { name = "K6_COGNITO_CLIENT_ID",         value = var.k6_cognito_client_id },
        { name = "K6_COGNITO_REGION",         value = var.aws_region },
        { name = "K6_COGNITO_USER_PASSWORD",         value = var.k6_cognito_user_password },
        { name = "K6_CLIENT_BASE_URL",           value = "https://${var.domain_name}" },
        { name = "K6_PROMETHEUS_RW_SERVER_URL",      value = var.k6_prometheus_rw_server_url },
        { name = "K6_PROMETHEUS_RW_USERNAME",        value = var.k6_prometheus_rw_username },
        { name = "K6_PROMETHEUS_RW_PASSWORD",        value = var.k6_prometheus_rw_password },
        { name = "K6_PROMETHEUS_RW_TREND_STATS", value = "p(50),p(95),p(99),min,max,count,sum" },
      ]

      logConfiguration = {
        logDriver = "awslogs"
        options = {
          "awslogs-group"         = local.log_group_ecs_k6
          "awslogs-region"        = var.aws_region
          "awslogs-stream-prefix" = "ecs"
        }
      }
    }
  ])

  tags = {
    Name      = "${var.project_name}-${var.environment}-k6"
    Component = "k6"
  }
}
