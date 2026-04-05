# =============================================================================
# Serverless Module  -  Input Variables
#
# All values received from the root module. No defaults for infrastructure
# identifiers  -  they must always be explicitly supplied.
# Defaults provided only for tunable operational parameters.
# =============================================================================


# =============================================================================
# Core Identity
# =============================================================================

variable "aws_region" {
  description = "AWS region"
  type        = string
}

variable "project_name" {
  description = "Project name for resource naming"
  type        = string
}

variable "environment" {
  description = "Environment name (dev, prod)"
  type        = string
}


# =============================================================================
# IAM Role ARNs (from security module)
# =============================================================================

variable "iam_role_lambda_logging_arn" {
  description = "IAM role ARN for Logging Lambda"
  type        = string
}

variable "iam_role_lambda_user_arn" {
  description = "IAM role ARN for User Lambda"
  type        = string
}

variable "iam_role_lambda_sftp_fetch_arn" {
  description = "IAM role ARN for SFTP Fetch Lambda"
  type        = string
}

variable "iam_role_lambda_s3_ingest_arn" {
  description = "IAM role ARN for S3 Ingest Lambda"
  type        = string
}

variable "iam_role_lambda_anomaly_detection_arn" {
  description = "IAM role ARN for Anomaly Detection Lambda"
  type        = string
}

variable "iam_role_lambda_email_arn" {
  description = "IAM role ARN for Email Lambda"
  type        = string
}

variable "iam_role_lambda_fraud_ai_explainer_arn" {
  description = "IAM role ARN for Fraud AI Explainer Lambda"
  type        = string
}

variable "iam_role_lambda_transaction_query_arn" {
  description = "IAM role ARN for Transaction Query Lambda"
  type        = string
}

variable "iam_role_lambda_audit_query_arn" {
  description = "IAM role ARN for Audit Query Lambda"
  type        = string
}


# =============================================================================
# Data Layer References
# =============================================================================

variable "dynamodb_table_accounts_name" {
  description = "DynamoDB Accounts table name"
  type        = string
}

variable "dynamodb_table_logs_name" {
  description = "DynamoDB Logs table name"
  type        = string
}

variable "dynamodb_table_users_name" {
  description = "DynamoDB Users table name"
  type        = string
}

variable "dynamodb_table_transactions_name" {
  description = "DynamoDB Transactions table name"
  type        = string
}


# =============================================================================
# Storage
# =============================================================================

variable "s3_sftp_bucket_name" {
  description = "SFTP S3 bucket name for SFTP Fetch Lambda"
  type        = string
}


# =============================================================================
# Auth
# =============================================================================

variable "cognito_user_pool_id" {
  description = "Cognito user pool ID"
  type        = string
}

variable "cognito_app_client_id" {
  description = "Cognito app client ID  -  injected as COGNITO_AUDIENCE into User Lambda"
  type        = string
}

variable "ses_sender_email" {
  description = "SES verified sender email for Verification and Notification Lambdas"
  type        = string
}


# =============================================================================
# Tunable Parameters (with defaults)
# =============================================================================

variable "lambda_log_retention_days" {
  description = "CloudWatch log retention in days for Lambda functions"
  type        = number
  default     = 365 # CKV_AWS_338: minimum 1 year for compliance
}

variable "kms_cloudwatch_arn" {
  description = "ARN of the CloudWatch Logs KMS key  -  used to encrypt all Lambda log groups at rest (CKV_AWS_158)"
  type        = string
}

variable "kms_lambda_arn" {
  description = "ARN of the customer-managed KMS key for Lambda environment variable encryption at rest"
  type        = string
}

variable "sftp_schedule_expression" {
  description = "EventBridge schedule expression for SFTP fetch (e.g. rate(5 minutes))"
  type        = string
  default     = "rate(5 minutes)"
}

variable "s3_ingest_schedule_expression" {
  description = "EventBridge schedule expression for S3 ingest (e.g. rate(5 minutes))"
  type        = string
  default     = "rate(5 minutes)"
}

variable "max_files_per_run" {
  description = "Maximum number of CSV files each Lambda processes per invocation. Remaining files are picked up on the next scheduled run."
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

variable "sftp_username" {
  description = "Username for SFTP server authentication"
  type        = string
  sensitive   = true
}

variable "sftp_password" {
  description = "Password for SFTP server authentication — use Secrets Manager in prod"
  type        = string
  sensitive   = true
}

variable "sftp_base_dir" {
  description = "Base directory on the SFTP server to read transaction files from"
  type        = string
}

variable "sftp_processed_dir" {
  description = "Directory on the SFTP server where fetched files are moved after successful upload (e.g. /processed)"
  type        = string
  default     = ""
}

variable "lambda_sftp_fetch_jar_path" {
  description = "Path to the built Java fat JAR for the SFTP Fetch Lambda (e.g. lambda-artifacts/transaction-service-lambda.jar)"
  type        = string
}

variable "lambda_anomaly_detection_jar_path" {
  description = "Path to the built Java fat JAR for the Anomaly Detection Lambda (e.g. lambda-artifacts/transaction-service-lambda.jar)"
  type        = string
}

variable "s3_incoming_prefix" {
  description = "S3 prefix under the SFTP bucket where new CSV files are uploaded (e.g. transactions/incoming/)"
  type        = string
  default     = "transactions/incoming/"
}

variable "s3_processed_prefix" {
  description = "S3 prefix where processed CSV files are moved after ingestion (e.g. transactions/processed/)"
  type        = string
  default     = "transactions/processed/"
}

# =============================================================================
# Phase 10  -  DynamoDB Stream ARNs
# =============================================================================

variable "dynamodb_stream_transactions_arn" {
  description = "DynamoDB Transactions table stream ARN  -  used by Transactions→Logging Lambda event source mapping"
  type        = string
}



# =============================================================================
# Phase 10  -  Lambda Reserved Concurrency
# =============================================================================

variable "lambda_reserved_concurrency" {
  description = "Reserved concurrent execution limits per Lambda function. Setting to 0 disables the function entirely  -  never set sftp_fetch to 0."
  type        = map(number)
  default = {
    logging            = -1
    user               = -1
    sftp_fetch         = -1
    s3_ingest          = -1
    anomaly_detection  = -1
    email              = -1
    fraud_ai_explainer = -1
    transaction_query  = -1
    audit_query        = -1
  }
}

variable "client_service_url" {
  description = "Full URL of the client service list endpoint, e.g. http://<alb-dns>/api/v1/clients. Required by the Transaction Query Lambda for the /agent route. Leave empty on first apply; set after ALB DNS is known."
  type        = string
  default     = ""
}

variable "user_service_url" {
  description = "Origin URL for user-service (scheme + host), e.g. https://crm.example.com. Audit Query Lambda appends /api/users/managed-agent-ids. Leave empty if not using scoped ADMIN logs yet."
  type        = string
  default     = ""
}

variable "iam_role_lambda_outbox_poller_arn" {
  description = "IAM role ARN for Transaction Outbox Poller Lambda"
  type        = string
}

variable "dynamodb_table_transaction_outbox_name" {
  description = "DynamoDB Transaction Outbox table name"
  type        = string
}

variable "outbox_poller_schedule_expression" {
  description = "EventBridge schedule expression for the outbox poller (e.g. rate(1 minute))"
  type        = string
  default     = "rate(1 minute)"
}


# =============================================================================
# EventBridge Bus Resource Policy  -  Publisher Role ARNs
# =============================================================================

variable "lambda_sftp_fetch_role_arn" {
  description = "ARN of the SFTP Fetch Lambda execution role  -  used in EventBridge bus resource policy"
  type        = string
}

variable "lambda_s3_ingest_role_arn" {
  description = "ARN of the S3 Ingest Lambda execution role  -  used in EventBridge bus resource policy"
  type        = string
}
