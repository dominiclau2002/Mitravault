# =============================================================================
# SFTP Pipeline Module
#
# Provisions AWS Transfer Family (managed SFTP endpoint) backed by the
# existing S3 SFTP bucket. External systems upload CSV transaction files
# via SFTP; Transfer Family writes them directly to S3 under the configured
# home directory prefix. The Lambda that processes these files is defined
# in the serverless module (aws_lambda_function.sftp_fetch).
#
# Resources: Transfer Family server + user, IAM roles for Transfer Family
# S3 access and CloudWatch logging, Secrets Manager SSH public key storage.
# =============================================================================


# =============================================================================
# Module-Level Locals
# =============================================================================

locals {
  transfer_server_name = "${var.project_name}-${var.environment}-sftp-server"
  transfer_user_name   = var.sftp_transfer_user_name
  log_group_transfer   = "/aws/transfer/${var.project_name}-${var.environment}"
}


# =============================================================================
# CloudWatch Log Group  -  Transfer Family Structured Logs
#
# Transfer Family emits structured access/error logs here. Pre-created with
# retention and KMS encryption consistent with all other log groups.
# =============================================================================

resource "aws_cloudwatch_log_group" "transfer" {
  name              = local.log_group_transfer
  retention_in_days = var.lambda_log_retention_days
  kms_key_id        = var.kms_cloudwatch_arn

  tags = {
    Name      = local.log_group_transfer
    Component = "transfer-logs"
  }
}


# =============================================================================
# IAM  -  Transfer Family Logging Role
#
# Allows Transfer Family to write structured logs to CloudWatch. Required by
# the aws_transfer_server logging_role attribute.
# =============================================================================

data "aws_caller_identity" "current" {}

resource "aws_iam_role" "transfer_logging" {
  name        = "${var.project_name}-${var.environment}-role-transfer-logging"
  description = "Allows AWS Transfer Family to write structured access/error logs to CloudWatch"

  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Principal = { Service = "transfer.amazonaws.com" }
      Action    = "sts:AssumeRole"
    }]
  })

  tags = {
    Name      = "${var.project_name}-${var.environment}-role-transfer-logging"
    Component = "transfer"
  }
}

resource "aws_iam_role_policy" "transfer_logging" {
  name = "CloudWatchLogsAccess"
  role = aws_iam_role.transfer_logging.id

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Sid    = "TransferLogging"
      Effect = "Allow"
      Action = [
        "logs:CreateLogStream",
        "logs:PutLogEvents",
      ]
      Resource = "${aws_cloudwatch_log_group.transfer.arn}:*"
    }]
  })
}


# =============================================================================
# IAM  -  Transfer Family S3 Access Role
#
# Assumed by Transfer Family on behalf of the SFTP user. Grants scoped
# read/write access to the SFTP bucket under the transactions/ prefix only.
# Also grants KMS decrypt/encrypt for the S3 bucket's SSE-KMS key.
# =============================================================================

resource "aws_iam_role" "transfer_s3_access" {
  name        = "${var.project_name}-${var.environment}-role-transfer-s3"
  description = "Grants Transfer Family SFTP user scoped S3 access to the SFTP bucket transactions/ prefix"

  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Principal = { Service = "transfer.amazonaws.com" }
      Action    = "sts:AssumeRole"
    }]
  })

  tags = {
    Name      = "${var.project_name}-${var.environment}-role-transfer-s3"
    Component = "transfer"
  }
}

resource "aws_iam_role_policy" "transfer_s3_access" {
  name = "S3SFTPBucketAccess"
  role = aws_iam_role.transfer_s3_access.id

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid      = "ListBucket"
        Effect   = "Allow"
        Action   = "s3:ListBucket"
        Resource = var.s3_sftp_bucket_arn
      },
      {
        Sid    = "ObjectAccess"
        Effect = "Allow"
        Action = [
          "s3:PutObject",
          "s3:GetObject",
          "s3:GetObjectVersion",
          "s3:DeleteObject",
          "s3:DeleteObjectVersion",
        ]
        Resource = "${var.s3_sftp_bucket_arn}/transactions/*"
      },
      {
        Sid    = "KMSAccess"
        Effect = "Allow"
        Action = [
          "kms:Decrypt",
          "kms:GenerateDataKey*",
          "kms:DescribeKey",
        ]
        Resource = var.kms_s3_arn
      },
    ]
  })
}


# =============================================================================
# AWS Transfer Family  -  SFTP Server
#
# Public endpoint type  -  generates a hostname like s-xxxx.server.transfer.
# <region>.amazonaws.com that external systems / bank SFTP clients connect to.
# =============================================================================

resource "aws_transfer_server" "sftp" {
  protocols              = ["SFTP"]
  identity_provider_type = "SERVICE_MANAGED"
  endpoint_type          = "PUBLIC"
  logging_role           = aws_iam_role.transfer_logging.arn

  structured_log_destinations = [
    "${aws_cloudwatch_log_group.transfer.arn}:*"
  ]

  tags = {
    Name      = local.transfer_server_name
    Component = "transfer"
  }
}


# =============================================================================
# Transfer Family SFTP User
#
# Home directory scoped to /<bucket>/transactions/incoming so the external
# system can only upload files into the landing zone prefix. The Lambda
# polls this same prefix.
# =============================================================================

resource "aws_transfer_user" "bank_upload" {
  server_id = aws_transfer_server.sftp.id
  user_name = local.transfer_user_name
  role      = aws_iam_role.transfer_s3_access.arn

  home_directory_type = "LOGICAL"

  home_directory_mappings {
    entry  = "/"
    target = "/${var.s3_sftp_bucket_name}/transactions/incoming"
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-transfer-user-${local.transfer_user_name}"
    Component = "transfer"
  }
}

resource "aws_transfer_ssh_key" "bank_upload" {
  server_id = aws_transfer_server.sftp.id
  user_name = aws_transfer_user.bank_upload.user_name
  body      = var.sftp_user_ssh_public_key
}
