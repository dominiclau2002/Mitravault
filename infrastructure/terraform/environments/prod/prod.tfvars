# =============================================================================
# Terraform Variables — Prod Environment
#
# Usage: terraform plan -var-file=environments/prod/prod.tfvars
# =============================================================================

# --- Core Identity ---
aws_region        = "ap-southeast-1"
environment       = "prod"
profile           = "itsa-g1t2"
project_name      = "g1t2-scrooge-bank"
enable_encryption = true

# --- Networking ---
vpc_cidr                 = "10.1.0.0/16"
availability_zones       = ["ap-southeast-1a", "ap-southeast-1b"]
public_subnet_cidrs      = ["10.1.1.0/24", "10.1.2.0/24"]
private_app_subnet_cidrs = ["10.1.10.0/24", "10.1.11.0/24"]
private_db_subnet_cidrs  = ["10.1.20.0/24", "10.1.21.0/24"]
app_port                 = 8080

# --- Data Storage ---
create_rds_cluster                  = true
rds_instance_class                  = "db.r6g.large"
rds_backup_retention_days           = 30
rds_database_name                   = "crmdb"
rds_deletion_protection             = true
rds_skip_final_snapshot             = false
elasticache_node_type               = "cache.r6g.large"
elasticache_snapshot_retention_days = 7

# --- Authentication ---
callback_urls    = ["https://<prod-domain>/callback"] # TODO: replace with real domain
logout_urls      = ["https://<prod-domain>/logout"]   # TODO: replace with real domain
ses_sender_email = "noreply@<prod-domain>"            # TODO: replace with real email

# --- Compute ---
ecs_task_cpu            = 1024
ecs_task_memory         = 2048
container_image_account = "public.ecr.aws/docker/library/httpd:2.4" # TODO: replace with real ECR image
container_image_client  = "public.ecr.aws/docker/library/httpd:2.4" # TODO: replace with real ECR image
health_check_path       = "/health"
ecs_log_retention_days  = 365
alb_deletion_protection = true

# --- Event-Driven ---
lambda_log_retention_days = 365
sftp_schedule_expression  = "rate(5 minutes)"
sftp_transfer_user_name  = "bankupload"
sftp_user_ssh_public_key = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAID+9lS15OnWuz7thhswYHVHGhNVt0K0ZocjrFclVVpgC bankupload-prod"

# --- EC2 Docker SFTP (direct ingestion) ---
sftp_host     = "54.197.129.237" 
sftp_port     = 2222
sftp_username = "scroogebank"
sftp_password = "scroogebank123"  # TODO: use Secrets Manager for prod
sftp_base_dir = "/upload"

# --- Frontend & CDN ---
domain_name       = "crm.cs301g1t2.com"  # Subdomain served by CloudFront + ALB HTTPS listeners
route53_zone_name = "cs301g1t2.com"      # Root hosted zone; domain_name is a subdomain of this
cloudfront_price_class = "PriceClass_200"

# --- Monitoring ---
alarm_email  = ""      # TODO: set ops email when ready
cost_center  = "CS301" # TODO: update if prod has different cost center
created_date = "2026-02-21"

# --- Multi-Environment Variables ---
dynamodb_deletion_protection = true
ecs_min_capacity             = 2
ecs_max_capacity             = 6
