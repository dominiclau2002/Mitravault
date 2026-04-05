# =============================================================================
# Terraform Variables — Dev Environment
#
# Usage: terraform plan -var-file=environments/dev/dev.tfvars
# =============================================================================

# --- Core Identity (Phase 1) ---
aws_region        = "ap-southeast-1"
environment       = "dev"
profile           = "itsa-g1t2"
project_name      = "itsa-testing-setup"
enable_encryption = true # Must remain true in prod; disabling breaks KMS-backed encryption on all data stores

# --- Networking (Phase 2) ---
vpc_cidr                 = "10.0.0.0/16"
availability_zones       = ["ap-southeast-1a", "ap-southeast-1b"]
public_subnet_cidrs      = ["10.0.1.0/24", "10.0.2.0/24"]
private_app_subnet_cidrs = ["10.0.10.0/24", "10.0.11.0/24"]
private_db_subnet_cidrs  = ["10.0.20.0/24", "10.0.21.0/24"]
app_port                 = 8080

# --- Data Storage (Phase 5) ---
create_rds_cluster                  = true # Free-tier account: Aurora requires account upgrade
rds_instance_class                  = "db.t3.medium"
rds_backup_retention_days           = 7
rds_database_name                   = "crmdb"
rds_deletion_protection             = true  # Set true for prod
rds_skip_final_snapshot             = false # Set false for prod
elasticache_node_type               = "cache.t3.micro"
elasticache_snapshot_retention_days = 7

# --- Authentication (Phase 6) ---
# cognito_domain_prefix = null  # Defaults to ${project_name}-${environment}
callback_urls    = ["https://itsag1t2.com/auth/callback", "http://localhost:5173/auth/callback"]
logout_urls      = ["https://itsag1t2.com/logout", "https://itsag1t2.com/login", "http://localhost:5173/login"]
ses_sender_email = "dominic.lau.2023@scis.smu.edu.sg" # Must verify in SES after first apply

# --- Compute (Phase 7) ---
ecs_task_cpu            = 512  # 0.25 vCPU (dev); 1024+ for prod
ecs_task_memory         = 1024 # MiB; must be compatible with cpu
container_image_account = "276374573009.dkr.ecr.ap-southeast-1.amazonaws.com/itsa-testing-setup-dev-account-service:3da33bf73f5392e2c38aba0d71898fc01a2450d8"
container_image_client  = "276374573009.dkr.ecr.ap-southeast-1.amazonaws.com/itsa-testing-setup-dev-client-service:8db6f103a81dcbf04924323cc57344bf1534057c"
health_check_path       = "/actuator/health"
ecs_log_retention_days  = 30   # Dev: 30 days (cost savings). Prod: set 365 (CKV_AWS_338 compliance baseline)
alb_deletion_protection = true # Set true for prod

# --- Event-Driven (Phase 8) ---
lambda_log_retention_days     = 30 # Dev: 30 days (cost savings). Prod: set 365 (CKV_AWS_338 compliance baseline)
sftp_schedule_expression      = "rate(5 minutes)"
s3_ingest_schedule_expression = "rate(5 minutes)"
sftp_host                     = "52.220.209.77"
sftp_port                     = "2222"
# sftp_username and sftp_password are managed in AWS Secrets Manager:
#   itsa-testing-setup/dev/sftp/credentials (JSON: username + password)
# Terraform reads them automatically via data.tf — no local setup needed.
sftp_base_dir      = "/upload"
sftp_processed_dir = "/upload/processed"

# Optional: SFTP on EC2 in this VPC (same region as Lambda). Set true + key + your IP/32, then apply -target=module.sftp-ec2.
enable_sftp_ec2   = true
sftp_ec2_key_name = "cs301-itsa-g1t2-sftpserver-key"
sftp_ec2_ssh_cidr = "116.14.61.140/32"

# --- Frontend & CDN (Phase 9) ---
domain_name            = "itsag1t2.com" # Custom domain served by CloudFront + ALB HTTPS listeners
route53_zone_name      = "itsag1t2.com" # Root hosted zone; domain_name is a subdomain of this
cloudfront_price_class = "PriceClass_All"

# --- Monitoring (Phase 10) ---
alarm_emails = [
  # CloudWatch alarm SNS subscriptions  -  each address receives an SNS opt-in confirmation email on first apply
  "dominic.lau.2023@scis.smu.edu.sg",
  "weibin.lau.2024@computing.smu.edu.sg",
]

cost_anomaly_emails = [
  # AWS Cost Anomaly Detection  -  direct email, no opt-in required
  # Mirrors the manually-created "Team Alert" subscription in the AWS account
  "reiwen.ing.2023@scis.smu.edu.sg",
  "weibin.lau.2024@scis.smu.edu.sg",
  "xavier.tey.2023@scis.smu.edu.sg",
  "regan.tan.2023@scis.smu.edu.sg",
  "yhchoo.2023@scis.smu.edu.sg",
  "matthew.ng.2023@scis.smu.edu.sg",
  "dominic.lau.2023@scis.smu.edu.sg",
]

# --- Multi-Environment Variables ---
cost_center                  = "CS301"
created_date                 = "2026-02-21"
dynamodb_deletion_protection = true
ecs_min_capacity             = 1
ecs_max_capacity             = 3
enable_autoscaling           = true
cloudfront_distribution_id   = "E2CWYBEKUPESMA"
cors_allowed_origins         = "https://itsag1t2.com"
client_service_url           = "https://itsag1t2.com/api/v1/clients"
user_service_url             = "https://itsag1t2.com"

# --- k6 Load Testing ---
k6_container_image = "276374573009.dkr.ecr.ap-southeast-1.amazonaws.com/itsa-testing-setup-dev-k6:latest"
