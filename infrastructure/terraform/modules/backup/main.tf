# =============================================================================
# AWS Backup  -  centralised backup policy for RDS + DynamoDB
#
# Implements NFR §2c (backup and restore strategy) and §9a/§9b (durable storage,
# data retention policies). Provides a single pane of glass in the AWS Backup
# console showing all backup jobs, recovery points, and restore history.
#
# Resources:
#   aws_kms_key                       -  encrypts recovery points at rest
#   aws_iam_role                      -  grants AWS Backup service access to resources
#   aws_backup_vault                  -  locked container storing recovery points
#   aws_backup_plan                   -  daily schedule + 30-day retention rule
#   aws_backup_selection              -  targets: RDS cluster + 4 DynamoDB tables
# =============================================================================

locals {
  name_prefix = "${var.project_name}-${var.environment}"

  # Combine RDS ARN (if cluster exists) with DynamoDB ARNs into one list
  backup_resources = compact(concat(
    var.rds_cluster_arn != null ? [var.rds_cluster_arn] : [],
    var.dynamodb_table_arns,
  ))
}

# =============================================================================
# KMS Key  -  encrypts all recovery points stored in the vault
# =============================================================================

resource "aws_kms_key" "backup" {
  description             = "${local.name_prefix} AWS Backup vault encryption key"
  deletion_window_in_days = 7
  enable_key_rotation     = true

  tags = {
    Name      = "${local.name_prefix}-kms-backup"
    Component = "backup"
  }
}

resource "aws_kms_alias" "backup" {
  name          = "alias/${local.name_prefix}-backup"
  target_key_id = aws_kms_key.backup.key_id
}

# =============================================================================
# IAM Role  -  allows AWS Backup service to snapshot RDS + DynamoDB
# =============================================================================

resource "aws_iam_role" "backup" {
  name = "${local.name_prefix}-backup-role"

  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Principal = { Service = "backup.amazonaws.com" }
      Action    = "sts:AssumeRole"
    }]
  })

  tags = {
    Name      = "${local.name_prefix}-backup-role"
    Component = "backup"
  }
}

# AWS-managed policies that grant Backup the permissions it needs
resource "aws_iam_role_policy_attachment" "backup" {
  role       = aws_iam_role.backup.name
  policy_arn = "arn:aws:iam::aws:policy/service-role/AWSBackupServiceRolePolicyForBackup"
}

resource "aws_iam_role_policy_attachment" "backup_restore" {
  role       = aws_iam_role.backup.name
  policy_arn = "arn:aws:iam::aws:policy/service-role/AWSBackupServiceRolePolicyForRestores"
}

# DynamoDB backup requires this additional managed policy
resource "aws_iam_role_policy_attachment" "backup_dynamodb" {
  role       = aws_iam_role.backup.name
  policy_arn = "arn:aws:iam::aws:policy/AWSBackupServiceRolePolicyForS3Backup"
}

# =============================================================================
# Backup Vault  -  stores all recovery points
# =============================================================================

resource "aws_backup_vault" "main" {
  name        = "${local.name_prefix}-backup-vault"
  kms_key_arn = aws_kms_key.backup.arn

  tags = {
    Name      = "${local.name_prefix}-backup-vault"
    Component = "backup"
  }
}

# =============================================================================
# Backup Plan  -  daily at 02:00 UTC, 30-day retention
# =============================================================================

resource "aws_backup_plan" "main" {
  name = "${local.name_prefix}-backup-plan"

  rule {
    rule_name         = "daily-${var.backup_retention_days}-day-retention"
    target_vault_name = aws_backup_vault.main.name

    # Run daily at 02:00 UTC (off-peak for ap-southeast-1)
    schedule = "cron(0 2 * * ? *)"

    # Start within 1 hour of scheduled time, abandon if not started within 2 hours
    start_window      = 60
    completion_window = 120

    lifecycle {
      delete_after = var.backup_retention_days
    }
  }

  tags = {
    Name      = "${local.name_prefix}-backup-plan"
    Component = "backup"
  }
}

# =============================================================================
# Backup Selection  -  which resources to back up
# =============================================================================

resource "aws_backup_selection" "main" {
  name         = "${local.name_prefix}-backup-selection"
  iam_role_arn = aws_iam_role.backup.arn
  plan_id      = aws_backup_plan.main.id

  resources = local.backup_resources
}
