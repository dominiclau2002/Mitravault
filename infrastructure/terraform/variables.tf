variable "aws_region" {
  description = "AWS region for resources"
  type        = string
  default     = "ap-southeast-1"
}

variable "environment" {
  description = "Environment name (dev, prod)"
  type        = string
  default     = "dev"

  validation {
    condition     = contains(["dev", "prod"], var.environment)
    error_message = "environment must be one of: dev, prod."
  }
}

variable "profile" {
  description = "AWS profile name"
  type        = string
  default     = "itsa-g1t2"
}

variable "project_name" {
  description = "Project name for resource naming"
  type        = string
  default     = "itsa-testing-setup"
}



variable "enable_encryption" {
  description = "Enable encryption for resources"
  type        = bool
  default     = true
}

variable "vpc_cidr" {
  description = "CIDR block for VPC"
  type        = string
  default     = "10.0.0.0/16"
}

variable "availability_zones" {
  description = "List of availability zones used for resources"
  type        = list(string)
  default     = ["ap-southeast-1a", "ap-southeast-1b"]
}

variable "public_subnet_cidrs" {
  description = "CIDR blocks for public subnets (ALB)"
  type        = list(string)
  default     = ["10.0.1.0/24", "10.0.2.0/24"]
}

variable "private_app_subnet_cidrs" {
  description = "CIDR blocks for private application subnets (ECS)"
  type        = list(string)
  default     = ["10.0.10.0/24", "10.0.11.0/24"]
}

variable "private_db_subnet_cidrs" {
  description = "CIDR blocks for private database subnets (RDS, ElastiCache)"
  type        = list(string)
  default     = ["10.0.20.0/24", "10.0.21.0/24"]
}

variable "app_port" {
  description = "Port that ECS application containers listen on (used in ALB target group and security group rules)"
  type        = number
  default     = 8080

  validation {
    condition     = var.app_port > 1024 && var.app_port <= 65535
    error_message = "app_port must be an unprivileged port (1025-65535)."
  }
}

# =============================================================================
# Phase 5: Data Storage Variables
# =============================================================================

variable "rds_instance_class" {
  description = "RDS Aurora instance class for writer and reader nodes (e.g. db.t3.medium for dev, db.r6g.large for prod)"
  type        = string
  default     = "db.t3.medium"
}

variable "rds_backup_retention_days" {
  description = "Number of days to retain RDS automated backups. 0 disables automated backups (free tier). Minimum 7 for dev, 30 for prod."
  type        = number
  default     = 7

  validation {
    condition     = var.rds_backup_retention_days >= 0 && var.rds_backup_retention_days <= 35
    error_message = "rds_backup_retention_days must be between 0 (disabled) and 35."
  }
}

variable "rds_database_name" {
  description = "Name of the initial PostgreSQL database created on the Aurora cluster"
  type        = string
  default     = "crmdb"
}

variable "create_rds_cluster" {
  description = "Set to false to skip Aurora cluster creation on free-tier AWS accounts (Aurora requires WithExpressConfiguration on free tier). Set true once account is upgraded."
  type        = bool
  default     = true
}

variable "rds_deletion_protection" {
  description = "Enable deletion protection on the Aurora cluster. Defaults to true for prod parity. Set to false only when terraform destroy is required in dev."
  type        = bool
  default     = true
}

variable "rds_skip_final_snapshot" {
  description = "Skip final snapshot on cluster deletion. Defaults to false for prod parity. Set to true only if terraform destroy is required in dev and no snapshot is needed."
  type        = bool
  default     = false
}

variable "elasticache_node_type" {
  description = "ElastiCache node type for Redis clusters (Account and Client). e.g. cache.t3.micro for dev, cache.r6g.large for prod."
  type        = string
  default     = "cache.t3.micro"
}

variable "elasticache_snapshot_retention_days" {
  description = "Number of days to retain automatic ElastiCache Redis snapshots. Aligned with Aurora backup retention baseline."
  type        = number
  default     = 7

  validation {
    condition     = var.elasticache_snapshot_retention_days >= 1
    error_message = "elasticache_snapshot_retention_days must be at least 1."
  }
}

# =============================================================================
# Phase 6: Authentication Variables
# =============================================================================

variable "cognito_domain_prefix" {
  description = "Cognito hosted UI domain prefix (must be globally unique across all AWS accounts). Defaults to project_name-environment."
  type        = string
  default     = null
}

variable "callback_urls" {
  description = "OAuth 2.0 callback URLs for the Cognito app client (e.g., http://localhost:3000/callback for dev)"
  type        = list(string)
}

variable "logout_urls" {
  description = "OAuth 2.0 logout redirect URLs for the Cognito app client"
  type        = list(string)
}

variable "ses_sender_email" {
  description = "Email address to verify as SES sender identity for Verification and Notification Lambdas"
  type        = string
}

# =============================================================================
# Phase 7: Compute & Application Tier Variables
# =============================================================================

variable "ecs_task_cpu" {
  description = "CPU units for ECS Fargate tasks (256 = 0.25 vCPU). Override in tfvars for prod."
  type        = number
  default     = 256
}

variable "ecs_task_memory" {
  description = "Memory in MiB for ECS Fargate tasks. Must be compatible with cpu value."
  type        = number
  default     = 512
}

variable "container_image_account" {
  description = "Container image URI for Account Service. Placeholder until real images are pushed to ECR."
  type        = string
  default     = "public.ecr.aws/docker/library/httpd:2.4"
}

variable "container_image_client" {
  description = "Container image URI for Client Service. Placeholder until real images are pushed to ECR."
  type        = string
  default     = "public.ecr.aws/docker/library/httpd:2.4"
}

variable "health_check_path" {
  description = "Health check path for ALB target groups"
  type        = string
  default     = "/actuator/health"
}

variable "ecs_log_retention_days" {
  description = "CloudWatch log retention in days for ECS container logs"
  type        = number
  default     = 365 # CKV_AWS_338: minimum 1 year for compliance
}

variable "alb_deletion_protection" {
  description = "Enable ALB deletion protection. Default false for dev; set true for prod via tfvars."
  type        = bool
  default     = false
}

# =============================================================================
# Phase 8: Event-Driven Architecture Variables
# =============================================================================

variable "lambda_log_retention_days" {
  description = "CloudWatch log retention in days for Lambda function logs"
  type        = number
  default     = 365 # CKV_AWS_338: minimum 1 year for compliance
}

variable "sftp_schedule_expression" {
  description = "EventBridge schedule expression for SFTP fetch trigger (e.g. rate(5 minutes), cron(0 * * * ? *))"
  type        = string
  default     = "rate(5 minutes)"
}

variable "s3_ingest_schedule_expression" {
  description = "EventBridge schedule expression for S3 ingest trigger (e.g. rate(5 minutes)). Controls how often the S3 Ingest Lambda polls for new CSV files uploaded by SFTP Fetch."
  type        = string
  default     = "rate(5 minutes)"
}

variable "max_files_per_run" {
  description = "Maximum number of CSV files each Lambda (sftp-fetch and s3-ingest) processes per invocation. Remaining files are picked up on the next scheduled run."
  type        = number
  default     = 2
}

variable "sftp_host" {
  description = "Hostname or IP of the SFTP server the sftp_fetch Lambda connects to"
  type        = string
}

variable "sftp_port" {
  description = "Port of the SFTP server (typically 22 or 2222)"
  type        = string
}

variable "sftp_base_dir" {
  description = "Base directory on the SFTP server to read transaction files from"
  type        = string
}

variable "sftp_processed_dir" {
  description = "Directory on the SFTP server where SFTP fetch moves processed files after upload"
  type        = string
  default     = ""
}

variable "enable_sftp_ec2" {
  description = "When true, provisions an optional EC2 instance + EIP in the project VPC for hosting SFTP (see module sftp-ec2)"
  type        = bool
  default     = false
}

variable "sftp_ec2_instance_name" {
  description = "Name tag for the SFTP EC2 instance (e.g. cs301-itsa-g1t2-sftpserver)"
  type        = string
  default     = "cs301-itsa-g1t2-sftpserver"
}

variable "sftp_ec2_key_name" {
  description = "EC2 key pair name in var.aws_region (required when enable_sftp_ec2 is true)"
  type        = string
  default     = ""
}

variable "sftp_ec2_ssh_cidr" {
  description = "CIDR allowed for SSH port 22 admin access (e.g. your public IP/32); required when enable_sftp_ec2 is true"
  type        = string
  default     = ""
}

variable "sftp_ec2_instance_type" {
  description = "Instance type for the optional SFTP EC2 host"
  type        = string
  default     = "t3.micro"
}

variable "lambda_sftp_fetch_jar_path" {
  description = "Path to the built Java fat JAR for the SFTP Fetch Lambda. Build with: mvn clean package -Plambda then copy to this path."
  type        = string
  default     = "lambda-artifacts/transaction-service-lambda.jar"
}

variable "lambda_anomaly_detection_jar_path" {
  description = "Path to the built Java fat JAR for the Anomaly Detection Lambda. Build with: mvn clean package -Plambda then copy to this path."
  type        = string
  default     = "lambda-artifacts/transaction-service-lambda.jar"
}

variable "s3_incoming_prefix" {
  description = "S3 prefix where Transfer Family uploads transaction CSV files"
  type        = string
  default     = "transactions/incoming/"
}

variable "s3_processed_prefix" {
  description = "S3 prefix where processed CSV files are moved after ingestion"
  type        = string
  default     = "transactions/processed/"
}


# =============================================================================
# Phase 9: Frontend & CDN Variables
# =============================================================================

variable "domain_name" {
  description = "Custom domain name for CloudFront and ALB (e.g. crm.example.com). Empty string (default) skips HTTPS listeners, ACM certs, and Route 53 records  -  CDN uses CloudFront default certificate."
  type        = string
  default     = ""

  validation {
    condition     = var.environment != "prod" || var.domain_name != ""
    error_message = "domain_name must be set for prod. An empty domain_name in prod falls back to TLSv1 on CloudFront and disables HTTPS enforcement."
  }
}

variable "cors_allowed_origins" {
  description = "Comma-separated list of allowed CORS origins for the client service."
  type        = string
  default     = "http://localhost:5173"
}

variable "client_service_url" {
  description = "Full URL of the client service list endpoint used by the Transaction Query Lambda for the /agent route, e.g. http://<alb-dns>/api/v1/clients. Leave empty on first apply; set after ALB DNS is known."
  type        = string
  default     = ""
}

variable "user_service_url" {
  description = "HTTPS origin for user-service (no path), used by Audit Query Lambda to call GET /api/users/managed-agent-ids, e.g. https://crm.example.com. Same host as the ALB as client_service_url but without the /api/v1/clients path."
  type        = string
  default     = ""
}

variable "route53_zone_name" {
  description = "Root Route 53 hosted zone name (e.g. itsag1t2.com). Must be one level up from domain_name. Used to look up the zone ID for ACM DNS validation and CloudFront alias records. Leave empty to use domain_name as zone lookup (only valid when domain_name is itself a root domain)."
  type        = string
  default     = ""
}

variable "cloudfront_price_class" {
  description = "CloudFront price class controlling which edge locations serve content. PriceClass_All = global coverage (default); PriceClass_200 = excludes South America and Australia; PriceClass_100 = North America and Europe only."
  type        = string
  default     = "PriceClass_All"

  validation {
    condition     = contains(["PriceClass_100", "PriceClass_200", "PriceClass_All"], var.cloudfront_price_class)
    error_message = "cloudfront_price_class must be one of: PriceClass_100, PriceClass_200, PriceClass_All."
  }
}


# =============================================================================
# Phase 10: Monitoring Variables
# =============================================================================

variable "alarm_emails" {
  description = "List of email addresses to subscribe to the CloudWatch alarm SNS topic. Each address receives an opt-in confirmation email on first apply. Empty list disables email subscriptions."
  type        = list(string)
  default     = []
}

variable "cost_anomaly_emails" {
  description = "List of email addresses to subscribe to the Cost Anomaly Detection subscription. Mirrors the manually-created Team Alert subscription. Empty list disables cost anomaly email alerts."
  type        = list(string)
  default     = []
}

# =============================================================================
# Multi-Environment Variables
# =============================================================================

variable "cost_center" {
  description = "Cost center tag for billing allocation"
  type        = string
  default     = "CS301"
}

variable "created_date" {
  description = "Project creation date tag (YYYY-MM-DD)"
  type        = string
  default     = "2026-02-21"
}

variable "dynamodb_deletion_protection" {
  description = "Enable deletion protection on all DynamoDB tables. Set true for prod."
  type        = bool
  default     = true
}

variable "enable_autoscaling" {
  description = "Whether to create ECS Application Auto Scaling targets and policies. Set false in dev to keep services at fixed task counts."
  type        = bool
  default     = true
}

variable "ecs_min_capacity" {
  description = "Minimum ECS service count for auto-scaling (per service)"
  type        = number
  default     = 1
}

variable "ecs_max_capacity" {
  description = "Maximum ECS service count for auto-scaling (per service)"
  type        = number
  default     = 3
}


variable "cloudfront_distribution_id" {
  description = "CloudFront distribution ID for the frontend — used to scope GitHub Actions invalidation permission"
  type        = string
}

variable "k6_container_image" {
  description = "Full ECR image URI for the k6 load-test container (built from k6/Dockerfile). Leave empty until the image is built and pushed."
  type        = string
  default     = ""
}

variable "k6_cognito_user_password" {
  description = "Password for the 100 k6 load-test Cognito users. Pass via -var flag or TF_VAR_k6_cognito_user_password — never commit to tfvars."
  type        = string
  sensitive   = true
  default     = ""
}

variable "k6_prometheus_rw_server_url" {
  description = "Grafana Cloud Prometheus Remote Write push URL (e.g. https://prometheus-prod-XX-prod-us-east-0.grafana.net/api/prom/push). Pass via secret.tfvars."
  type        = string
  default     = ""
}

variable "k6_prometheus_rw_username" {
  description = "Grafana Cloud Prometheus instance ID (numeric username for Remote Write Basic Auth). Pass via secret.tfvars."
  type        = string
  default     = ""
}

variable "k6_prometheus_rw_password" {
  description = "Grafana Cloud access policy token for Prometheus Remote Write (glc_... token). Pass via secret.tfvars — never commit to tfvars."
  type        = string
  sensitive   = true
  default     = ""
}
