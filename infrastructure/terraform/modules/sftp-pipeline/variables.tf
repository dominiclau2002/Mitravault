# =============================================================================
# SFTP Pipeline Module  -  Input Variables
#
# All values received from the root module. No defaults for infrastructure
# identifiers  -  they must always be explicitly supplied.
# =============================================================================


# =============================================================================
# Core Identity
# =============================================================================

variable "project_name" {
  description = "Project name for resource naming"
  type        = string
}

variable "environment" {
  description = "Environment name (dev, prod)"
  type        = string
}

variable "aws_region" {
  description = "AWS region"
  type        = string
}


# =============================================================================
# Storage  -  S3 SFTP Bucket (from storage module)
# =============================================================================

variable "s3_sftp_bucket_name" {
  description = "Name of the existing S3 SFTP bucket where Transfer Family stores uploaded files"
  type        = string
}

variable "s3_sftp_bucket_arn" {
  description = "ARN of the existing S3 SFTP bucket  -  used for IAM policy scoping"
  type        = string
}


# =============================================================================
# KMS Keys (from security module)
# =============================================================================

variable "kms_cloudwatch_arn" {
  description = "ARN of the KMS key for CloudWatch Logs encryption"
  type        = string
}

variable "kms_s3_arn" {
  description = "ARN of the KMS key for S3 SSE-KMS  -  Transfer Family needs decrypt/encrypt for bucket access"
  type        = string
}


# =============================================================================
# Transfer Family User Configuration
# =============================================================================

variable "sftp_transfer_user_name" {
  description = "SFTP username for the Transfer Family user (e.g. bankupload)"
  type        = string
  default     = "bankupload"
}

variable "sftp_user_ssh_public_key" {
  description = "SSH public key for the Transfer Family SFTP user (ssh-rsa AAAA... format)"
  type        = string
  sensitive   = true
}


# =============================================================================
# Operational Parameters
# =============================================================================

variable "lambda_log_retention_days" {
  description = "CloudWatch log retention in days for Transfer Family log group"
  type        = number
  default     = 365
}
