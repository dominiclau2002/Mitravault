# =============================================================================
# Serverless Module
#
# Contains: SQS queues (Logging + Fraud Notification + DLQ), CloudWatch log
# groups (one per Lambda), 6 Lambda functions (Verification, Logging, User,
# SFTP Fetch, Anomaly Detection, Notification), Lambda event source mappings
# (SQS triggers), EventBridge rules + targets (SFTP schedule + transaction
# review routing), and Lambda resource-based permissions for EventBridge.
#
# Architecture: Event-driven pipeline. SFTP Fetch Lambda runs on a schedule,
# drops transaction files, emits transaction-for-review events to the default
# EventBridge bus, which routes them to Anomaly Detection Lambda. Anomaly
# Detection publishes fraud events to the Fraud Notification SQS queue, which
# triggers the Notification Lambda. The Logging Lambda drains the Logging SQS
# queue (written to by ECS services). All Lambdas run outside the VPC and
# reach AWS APIs via public endpoints.
# =============================================================================


# =============================================================================
# Module-Level Locals
#
# Recomputed from project_name + environment (same formulas as root locals.tf).
# Modules do not inherit root locals  -  must be defined locally.
# =============================================================================

locals {
  # Lambda function names
  lambda_logging_name      = "${var.project_name}-${var.environment}-logging"
  lambda_user_name         = "${var.project_name}-${var.environment}-user"
  lambda_sftp_fetch_name   = "${var.project_name}-${var.environment}-sftp-fetch"
  lambda_s3_ingest_name    = "${var.project_name}-${var.environment}-s3-ingest"
  lambda_anomaly_name      = "${var.project_name}-${var.environment}-anomaly-detection"
  # CloudWatch log group names (must match /aws/lambda/<function-name> convention)
  log_group_lambda_logging      = "/aws/lambda/${local.lambda_logging_name}"
  log_group_lambda_user         = "/aws/lambda/${local.lambda_user_name}"
  log_group_lambda_sftp_fetch   = "/aws/lambda/${local.lambda_sftp_fetch_name}"
  log_group_lambda_s3_ingest    = "/aws/lambda/${local.lambda_s3_ingest_name}"
  log_group_lambda_anomaly      = "/aws/lambda/${local.lambda_anomaly_name}"

  # SQS queue names
  sqs_queue_logging_name                = "${var.project_name}-${var.environment}-queue-logging"
  sqs_queue_fraud_notification_name     = "${var.project_name}-${var.environment}-queue-fraud-notification"
  sqs_queue_fraud_permanent_errors_name = "${var.project_name}-${var.environment}-queue-fraud-notification-permanent-errors"
  sqs_queue_email_notifications_name    = "${var.project_name}-${var.environment}-queue-email-notifications"
  sqs_queue_reassignment_name           = "${var.project_name}-${var.environment}-queue-client-agent-reassignment"

  # Lambda function names (email)
  lambda_email_name             = "${var.project_name}-${var.environment}-email"
  lambda_transaction_query_name = "${var.project_name}-${var.environment}-transaction-query"
  lambda_audit_query_name       = "${var.project_name}-${var.environment}-audit-query"

  # CloudWatch log group names (email + transaction-query Lambdas)
  log_group_lambda_email             = "/aws/lambda/${var.project_name}-${var.environment}-email"
  log_group_lambda_transaction_query = "/aws/lambda/${var.project_name}-${var.environment}-transaction-query"
  log_group_lambda_audit_query       = "/aws/lambda/${var.project_name}-${var.environment}-audit-query"

  # Lambda function names (fraud AI explainer)
  lambda_fraud_ai_explainer_name = "${var.project_name}-${var.environment}-fraud-ai-explainer"

  # Lambda function name (outbox poller)
  lambda_outbox_poller_name      = "${var.project_name}-${var.environment}-outbox-poller"
  log_group_lambda_outbox_poller = "/aws/lambda/${var.project_name}-${var.environment}-outbox-poller"
}

data "aws_caller_identity" "current" {}


# =============================================================================
# Lambda Placeholder Archive
#
# Packages index.py into a zip file consumed by all 6 Lambda functions.
# Each function uses the same placeholder until real application code is
# deployed via CI/CD. source_code_hash ensures Terraform detects file changes.
# =============================================================================

# Zip the placeholder handler so all 6 Lambda functions share one deployment package
data "archive_file" "lambda_placeholder" {
  type        = "zip"
  source_file = "${path.module}/lambda_placeholder/index.py"
  output_path = "${path.module}/lambda_placeholder/placeholder.zip"
}

# Packages the Fraud AI Explainer handler directly from source so Terraform deploys
# and updates it without a separate CI/CD step. source_code_hash triggers redeployment
# whenever handler.py changes.
data "archive_file" "lambda_fraud_ai_explainer" {
  type        = "zip"
  source_file = "${path.root}/../../fraud-ai-explainer-lambda/handler.py"
  output_path = "${path.module}/lambda_fraud_ai_explainer.zip"
}


# =============================================================================
# SQS Queues
#
# Two logical queues:
#   1. Logging  -  best-effort audit trail written by ECS services; no DLQ
#      because missed log entries are non-critical and do not need reprocessing.
#   2. Fraud Notification  -  critical path; DLQ captures messages that fail
#      3 processing attempts so no fraud alert is silently dropped.
# Both use SSE-SQS (AWS-managed)  -  messages are transient operational data,
# not long-lived PII, so AWS-managed encryption is sufficient here.
# =============================================================================

# Dead-letter queue for the Logging queue  -  captures audit log messages that
# fail 3 processing attempts so failed entries are not silently dropped.
# Without this, a Logging Lambda crash loop would permanently lose audit records.
resource "aws_sqs_queue" "logging_dlq" {
  name = "${local.sqs_queue_logging_name}-dlq"

  # Match parent queue retention so failed messages remain inspectable
  message_retention_seconds = 345600

  sqs_managed_sse_enabled = true

  tags = {
    Name      = "${local.sqs_queue_logging_name}-dlq"
    Component = "sqs"
  }
}

# Logging queue  -  receives audit log events from ECS Account and Client services
resource "aws_sqs_queue" "logging" {
  name = local.sqs_queue_logging_name

  # 4-day retention gives enough window for the Logging Lambda to drain the queue
  # if past 4 days, throw away the logs(expire)
  message_retention_seconds = 345600

  # 30 s visibility timeout = 6× the Logging Lambda's 5 s execution timeout
  # (AWS recommendation: visibility timeout >= 6× function timeout)
  # When Lambda picks up a message to process it, SQS hides that message from everyone else for 30 seconds. This
  # prevents two Lambda instances from processing the same message simultaneously.
  visibility_timeout_seconds = 30

  # SSE-SQS (AWS-managed)  -  adequate for transient log payloads
  sqs_managed_sse_enabled = true

  # After 3 failed processing attempts, route to DLQ so failed audit entries
  # are not silently dropped and can be investigated or replayed.
  redrive_policy = jsonencode({
    deadLetterTargetArn = aws_sqs_queue.logging_dlq.arn
    maxReceiveCount     = 3
  })

  tags = {
    Name      = local.sqs_queue_logging_name
    Component = "sqs"
  }
}

# Dead-letter queue for the Fraud Notification queue  -  captures messages that
# fail 3 processing attempts so no fraud alert is silently discarded
resource "aws_sqs_queue" "fraud_notification_dlq" {
  name = "${local.sqs_queue_fraud_notification_name}-dlq"

  # Match parent queue retention so poison messages are visible for the same window
  message_retention_seconds = 1209600

  sqs_managed_sse_enabled = true

  tags = {
    Name      = "${local.sqs_queue_fraud_notification_name}-dlq"
    Component = "sqs"
  }
}

# Separate resource to break the circular dependency:
# fraud_notification_dlq.redrive_allow_policy → fraud_notification.arn
# fraud_notification.redrive_policy           → fraud_notification_dlq.arn
# Terraform resolves this by creating both queues first, then applying the policy.
resource "aws_sqs_queue_redrive_allow_policy" "fraud_notification_dlq" {
  queue_url = aws_sqs_queue.fraud_notification_dlq.url

  # Permit StartMessageMoveTask from the parent fraud_notification queue only.
  # byQueue: only the explicit source ARN can initiate redrive — no cross-queue leakage.
  # Enables the AWS Console "Redrive messages" button and StartMessageMoveTask API.
  redrive_allow_policy = jsonencode({
    redrivePermission = "byQueue"
    sourceQueueArns   = [aws_sqs_queue.fraud_notification.arn]
  })
}

# Fraud Notification queue  -  receives fraud events from Anomaly Detection Lambda;
# triggers the Notification Lambda to alert the assigned agent via SES email
resource "aws_sqs_queue" "fraud_notification" {
  name = local.sqs_queue_fraud_notification_name

  # 14-day retention  -  fraud alerts are critical; retain long enough for manual review
  message_retention_seconds = 1209600

  # 60 s visibility timeout = 6× the Notification Lambda's 10 s execution timeout
  visibility_timeout_seconds = 180 # 6x the Notification Lambda's 30 s timeout (longer processing time due to Bedrock invocation)

  sqs_managed_sse_enabled = true

  # After 3 failed processing attempts, route to DLQ for investigation
  redrive_policy = jsonencode({
    deadLetterTargetArn = aws_sqs_queue.fraud_notification_dlq.arn
    maxReceiveCount     = 3
  })

  tags = {
    Name      = local.sqs_queue_fraud_notification_name
    Component = "sqs"
  }
}

# Permanent errors queue — receives fraud alerts that failed with unrecoverable data
# errors (missing transaction, no agent_id, no agent email). These cannot be retried
# and are parked here for ops investigation. No redrive policy — this is the terminus.
resource "aws_sqs_queue" "fraud_permanent_errors" {
  name = local.sqs_queue_fraud_permanent_errors_name

  # 14-day retention — match fraud DLQ; gives ops time to investigate before purge
  message_retention_seconds = 1209600

  sqs_managed_sse_enabled = true

  tags = {
    Name      = local.sqs_queue_fraud_permanent_errors_name
    Component = "sqs"
  }
}


# =============================================================================
# CloudWatch Log Groups  -  Lambda
#
# Pre-created so Lambda does not auto-create them without retention policies.
# Names follow the /aws/lambda/<function-name> convention  -  Lambda will
# automatically write to the matching group without additional configuration.
# =============================================================================

# Log group for Logging Lambda (drains ECS audit events from the Logging SQS queue)
resource "aws_cloudwatch_log_group" "lambda_logging" {
  name              = local.log_group_lambda_logging
  retention_in_days = var.lambda_log_retention_days
  kms_key_id        = var.kms_cloudwatch_arn

  tags = {
    Name      = local.log_group_lambda_logging
    Component = "lambda-logs"
  }
}

# Log group for User Lambda (Cognito user management  -  create, update, disable)
resource "aws_cloudwatch_log_group" "lambda_user" {
  name              = local.log_group_lambda_user
  retention_in_days = var.lambda_log_retention_days
  kms_key_id        = var.kms_cloudwatch_arn

  tags = {
    Name      = local.log_group_lambda_user
    Component = "lambda-logs"
  }
}

# Log group for SFTP Fetch Lambda (scheduled retrieval of transaction files from S3)
resource "aws_cloudwatch_log_group" "lambda_sftp_fetch" {
  name              = local.log_group_lambda_sftp_fetch
  retention_in_days = var.lambda_log_retention_days
  kms_key_id        = var.kms_cloudwatch_arn

  tags = {
    Name      = local.log_group_lambda_sftp_fetch
    Component = "lambda-logs"
  }
}

# Log group for S3 Ingest Lambda (processes transaction CSVs from S3 incoming prefix)
resource "aws_cloudwatch_log_group" "lambda_s3_ingest" {
  name              = local.log_group_lambda_s3_ingest
  retention_in_days = var.lambda_log_retention_days
  kms_key_id        = var.kms_cloudwatch_arn

  tags = {
    Name      = local.log_group_lambda_s3_ingest
    Component = "lambda-logs"
  }
}

# Log group for Anomaly Detection Lambda (transaction scoring, fraud event emission)
resource "aws_cloudwatch_log_group" "lambda_anomaly" {
  name              = local.log_group_lambda_anomaly
  retention_in_days = var.lambda_log_retention_days
  kms_key_id        = var.kms_cloudwatch_arn

  tags = {
    Name      = local.log_group_lambda_anomaly
    Component = "lambda-logs"
  }
}

# Log group for Fraud AI Explainer Lambda (Bedrock enrichment step in the fraud pipeline)
resource "aws_cloudwatch_log_group" "lambda_fraud_ai_explainer" {
  name              = "/aws/lambda/${local.lambda_fraud_ai_explainer_name}"
  retention_in_days = var.lambda_log_retention_days
  kms_key_id        = var.kms_cloudwatch_arn

  tags = {
    Name      = "/aws/lambda/${local.lambda_fraud_ai_explainer_name}"
    Component = "lambda-logs"
  }
}


# =============================================================================
# Lambda Functions
#
# All 6 functions share the same placeholder deployment package (index.py).
# publish = true creates a numbered version on each deploy, enabling future
# traffic-shifting aliases (canary deployments).
# No vpc_config  -  Lambdas reach AWS APIs via public endpoints; placing them
# inside the VPC would require NAT Gateway egress and add cold-start latency
# with no security benefit for these workloads.
# depends_on the matching log group ensures the group exists before Lambda
# attempts to write its first log stream, preventing a race condition.
# =============================================================================

# Logging Lambda  -  drains the Logging SQS queue and persists audit records to
# DynamoDB Logs table; triggered via SQS event source mapping below
resource "aws_lambda_function" "logging" {
  function_name = local.lambda_logging_name
  role          = var.iam_role_lambda_logging_arn

  runtime          = "python3.12"
  handler          = "handler.handler"
  filename         = data.archive_file.lambda_placeholder.output_path
  source_code_hash = data.archive_file.lambda_placeholder.output_base64sha256
  publish          = true

  # 5 s  -  each batch write to DynamoDB is fast; tight timeout surfaces hangs quickly
  timeout     = 5
  memory_size = 128

  reserved_concurrent_executions = var.lambda_reserved_concurrency["logging"]
  kms_key_arn                    = var.kms_lambda_arn

  environment {
    variables = {
      ENVIRONMENT         = var.environment
      DYNAMODB_TABLE_LOGS = var.dynamodb_table_logs_name
    }
  }

  depends_on = [aws_cloudwatch_log_group.lambda_logging]

  lifecycle {
    ignore_changes = [filename, source_code_hash]
  }

  tags = {
    Name      = local.lambda_logging_name
    Component = "lambda"
  }
}

# User Lambda  -  Cognito user management operations (create agent, update attributes,
# disable/enable accounts); invoked synchronously by the Account Service via IAM
resource "aws_lambda_function" "user" {
  function_name = local.lambda_user_name
  role          = var.iam_role_lambda_user_arn

  package_type = "Image"
  image_uri    = "${aws_ecr_repository.lambda_user.repository_url}:latest"
  publish      = true

  # 10 s  -  Cognito AdminCreate/Update calls are sub-second; headroom for retries
  timeout     = 10
  memory_size = 128

  reserved_concurrent_executions = var.lambda_reserved_concurrency["user"]
  kms_key_arn                    = var.kms_lambda_arn

  environment {
    variables = {
      ENVIRONMENT                = var.environment
      COGNITO_USER_POOL_ID       = var.cognito_user_pool_id
      COGNITO_AUDIENCE           = var.cognito_app_client_id
      COGNITO_ISSUER_URI         = "https://cognito-idp.${var.aws_region}.amazonaws.com/${var.cognito_user_pool_id}"
      COGNITO_JWKS_URI           = "https://cognito-idp.${var.aws_region}.amazonaws.com/${var.cognito_user_pool_id}/.well-known/jwks.json"
      DYNAMODB_TABLE_NAME        = var.dynamodb_table_users_name
      REASSIGNMENT_SQS_QUEUE_URL = aws_sqs_queue.reassignment.url
      SQS_REGION                 = var.aws_region
    }
  }

  lifecycle {
    ignore_changes = [image_uri]
  }

  depends_on = [aws_cloudwatch_log_group.lambda_user]

  tags = {
    Name      = local.lambda_user_name
    Component = "lambda"
  }
}

# Upload SFTP Fetch JAR to S3 before Lambda deployment.
# Direct upload to Lambda is capped at ~70 MB; the fat JAR exceeds this limit.
# Uses the existing SFTP bucket under a lambda-artifacts/ prefix.
#
# lifecycle.ignore_changes: teammates who don't have the JAR locally should not
# trigger a destroy or re-upload. To force a re-deploy after a code change, run:
#   terraform apply -replace=module.serverless.aws_s3_object.lambda_sftp_fetch_jar
resource "aws_s3_object" "lambda_sftp_fetch_jar" {
  bucket = var.s3_sftp_bucket_name
  key    = "lambda-artifacts/sftp-fetch-lambda.jar"
  source = var.lambda_sftp_fetch_jar_path
  etag   = try(filemd5(var.lambda_sftp_fetch_jar_path), null)

  lifecycle {
    ignore_changes = [source, etag]
  }
}

# SFTP Fetch Lambda  -  runs on the EventBridge schedule; reads new transaction CSV
# files from the SFTP S3 bucket (transactions/incoming/ prefix), parses them,
# writes rows to the DynamoDB Transactions table, moves processed files to
# the transactions/processed/ prefix for idempotency, and publishes each
# transaction to EventBridge for fraud detection.
# Java 17 runtime  -  deployed as a fat JAR built from the transaction service.
# 1024 MB  -  Java cold start and CSV parsing are more memory-intensive than Python.
# 300 s timeout (5 min)  -  handles large batch files with thousands of records.
resource "aws_lambda_function" "sftp_fetch" {
  function_name = local.lambda_sftp_fetch_name
  role          = var.iam_role_lambda_sftp_fetch_arn

  runtime = "java17"
  handler = "com.scrooge.transaction.lambda.SftpIngestHandler::handleRequest"

  # Always deploy from S3 (JAR exceeds Lambda's 70 MB direct-upload limit).
  # source_code_hash ignored so teammates without the JAR don't revert the
  # deployed code back to the placeholder on their next apply.
  s3_bucket        = var.s3_sftp_bucket_name
  s3_key           = "lambda-artifacts/sftp-fetch-lambda.jar"
  source_code_hash = try(filebase64sha256(var.lambda_sftp_fetch_jar_path), null)
  publish          = true

  timeout     = 300
  memory_size = 1024

  reserved_concurrent_executions = var.lambda_reserved_concurrency["sftp_fetch"]
  kms_key_arn                    = var.kms_lambda_arn

  environment {
    variables = {
      ENVIRONMENT                 = var.environment
      S3_BUCKET_SFTP              = var.s3_sftp_bucket_name
      S3_INCOMING_PREFIX          = var.s3_incoming_prefix
      S3_PROCESSED_PREFIX         = var.s3_processed_prefix
      DYNAMODB_TABLE_TRANSACTIONS = var.dynamodb_table_transactions_name
      AWS_REGION_OVERRIDE         = var.aws_region
      # SFTP server connection details — set per environment via tfvars
      SFTP_HOST          = var.sftp_host
      SFTP_PORT          = var.sftp_port
      SFTP_USERNAME      = var.sftp_username
      SFTP_PASSWORD      = var.sftp_password
      SFTP_BASE_DIR      = var.sftp_base_dir
      SFTP_PROCESSED_DIR = var.sftp_processed_dir
      MAX_FILES_PER_RUN  = tostring(var.max_files_per_run)
    }
  }

  lifecycle {
    ignore_changes = [source_code_hash]
  }

  depends_on = [aws_cloudwatch_log_group.lambda_sftp_fetch, aws_s3_object.lambda_sftp_fetch_jar]

  tags = {
    Name      = local.lambda_sftp_fetch_name
    Component = "lambda"
  }
}

# S3 Ingest Lambda  -  triggered by EventBridge on a recurring schedule;
# polls the S3 SFTP bucket under transactions/incoming/, parses CSV rows via
# TransactionIngestHelper, writes them to DynamoDB, moves files to
# transactions/processed/, and publishes transaction-for-review events to
# EventBridge for downstream fraud detection.
# Uses the same JAR as sftp_fetch (different handler class).
resource "aws_lambda_function" "s3_ingest" {
  function_name = local.lambda_s3_ingest_name
  role          = var.iam_role_lambda_s3_ingest_arn

  runtime = "java17"
  handler = "com.scrooge.transaction.lambda.S3IngestHandler::handleRequest"

  s3_bucket        = var.s3_sftp_bucket_name
  s3_key           = "lambda-artifacts/sftp-fetch-lambda.jar"
  source_code_hash = try(filebase64sha256(var.lambda_sftp_fetch_jar_path), null)
  publish          = true

  timeout     = 300
  memory_size = 1024

  reserved_concurrent_executions = var.lambda_reserved_concurrency["s3_ingest"]
  kms_key_arn                    = var.kms_lambda_arn

  environment {
    variables = {
      ENVIRONMENT                 = var.environment
      S3_BUCKET_SFTP              = var.s3_sftp_bucket_name
      S3_INCOMING_PREFIX          = var.s3_incoming_prefix
      S3_PROCESSED_PREFIX         = var.s3_processed_prefix
      DYNAMODB_TABLE_TRANSACTIONS = var.dynamodb_table_transactions_name
      EVENT_BUS_NAME              = "default"
      MAX_FILES_PER_RUN           = tostring(var.max_files_per_run)
    }
  }

  lifecycle {
    ignore_changes = [source_code_hash]
  }

  depends_on = [aws_cloudwatch_log_group.lambda_s3_ingest, aws_s3_object.lambda_sftp_fetch_jar]

  tags = {
    Name      = local.lambda_s3_ingest_name
    Component = "lambda"
  }
}

# Transaction Query Lambda  -  ALB-facing HTTP handler that exposes GET /api/transactions/*
# to the frontend. Reads directly from DynamoDB (ClientTimeIndex GSI for client queries,
# primary key for single-item lookup). For the /agent route, calls the client service via
# the ALB to resolve the agent's client list before querying DynamoDB.
# Uses the same fat JAR as sftp_fetch and s3_ingest (different handler class).
# 512 MB / 30 s  -  DynamoDB reads are fast; 30 s gives headroom for /agent's HTTP call.
resource "aws_cloudwatch_log_group" "lambda_transaction_query" {
  name              = local.log_group_lambda_transaction_query
  retention_in_days = var.lambda_log_retention_days
  kms_key_id        = var.kms_cloudwatch_arn

  tags = {
    Name      = local.log_group_lambda_transaction_query
    Component = "lambda"
  }
}

resource "aws_cloudwatch_log_group" "lambda_audit_query" {
  name              = local.log_group_lambda_audit_query
  retention_in_days = var.lambda_log_retention_days
  kms_key_id        = var.kms_cloudwatch_arn

  tags = {
    Name      = local.log_group_lambda_audit_query
    Component = "lambda"
  }
}

resource "aws_lambda_function" "transaction_query" {
  function_name = local.lambda_transaction_query_name
  role          = var.iam_role_lambda_transaction_query_arn

  runtime = "java17"
  handler = "com.scrooge.transaction.lambda.TransactionQueryHandler::handleRequest"

  # Reuses the same fat JAR as s3_ingest  -  all Lambda handlers share one artifact.
  # To force a re-deploy after a code change, run:
  #   terraform apply -replace=module.serverless.aws_s3_object.lambda_sftp_fetch_jar
  s3_bucket        = var.s3_sftp_bucket_name
  s3_key           = "lambda-artifacts/sftp-fetch-lambda.jar"
  source_code_hash = try(filebase64sha256(var.lambda_sftp_fetch_jar_path), null)
  publish          = true

  timeout     = 30
  memory_size = 512

  reserved_concurrent_executions = var.lambda_reserved_concurrency["transaction_query"]
  kms_key_arn                    = var.kms_lambda_arn

  environment {
    variables = {
      ENVIRONMENT                        = var.environment
      DYNAMODB_TABLE_TRANSACTIONS        = var.dynamodb_table_transactions_name
      CLIENT_SERVICE_URL                 = var.client_service_url
      AWS_REGION_OVERRIDE                = var.aws_region
      SQS_QUEUE_EMAIL_NOTIFICATIONS_URL  = aws_sqs_queue.email_notifications.url
    }
  }

  lifecycle {
    ignore_changes = [source_code_hash]
  }

  depends_on = [aws_cloudwatch_log_group.lambda_transaction_query, aws_s3_object.lambda_sftp_fetch_jar]

  tags = {
    Name      = local.lambda_transaction_query_name
    Component = "lambda"
  }
}

resource "aws_lambda_function" "audit_query" {
  function_name = local.lambda_audit_query_name
  role          = var.iam_role_lambda_audit_query_arn

  runtime          = "python3.12"
  handler          = "handler.handler"
  filename         = data.archive_file.lambda_placeholder.output_path
  source_code_hash = data.archive_file.lambda_placeholder.output_base64sha256
  publish          = true

  timeout     = 10
  memory_size = 256

  reserved_concurrent_executions = var.lambda_reserved_concurrency["audit_query"]
  kms_key_arn                    = var.kms_lambda_arn

  environment {
    variables = {
      ENVIRONMENT         = var.environment
      DYNAMODB_TABLE_LOGS = var.dynamodb_table_logs_name
      CLIENT_SERVICE_URL  = var.client_service_url
      USER_SERVICE_URL    = var.user_service_url
      COGNITO_AUDIENCE    = var.cognito_app_client_id
      COGNITO_ISSUER_URI  = "https://cognito-idp.${var.aws_region}.amazonaws.com/${var.cognito_user_pool_id}"
      COGNITO_JWKS_URI    = "https://cognito-idp.${var.aws_region}.amazonaws.com/${var.cognito_user_pool_id}/.well-known/jwks.json"
    }
  }

  depends_on = [aws_cloudwatch_log_group.lambda_audit_query]

  lifecycle {
    ignore_changes = [filename, source_code_hash]
  }

  tags = {
    Name      = local.lambda_audit_query_name
    Component = "lambda"
  }
}

# Upload anomaly detection JAR to S3 before Lambda deployment.
# Direct upload to Lambda is capped at ~70 MB; the fat JAR exceeds this limit.
# Uses the existing SFTP bucket under a lambda-artifacts/ prefix.
#
# lifecycle.ignore_changes: teammates who don't have the JAR locally should not
# trigger a destroy or re-upload. count is always 1 so the resource is never
# destroyed just because the local file is absent. To force a re-deploy after
# a code change, run:
#   terraform apply -replace=module.serverless.aws_s3_object.lambda_anomaly_detection_jar[0]
resource "aws_s3_object" "lambda_anomaly_detection_jar" {
  bucket = var.s3_sftp_bucket_name
  key    = "lambda-artifacts/anomaly-detection-lambda.jar"
  source = var.lambda_anomaly_detection_jar_path
  etag   = try(filemd5(var.lambda_anomaly_detection_jar_path), null)

  lifecycle {
    ignore_changes = [source, etag]
  }
}

# Anomaly Detection Lambda  -  receives transaction-for-review events from EventBridge,
# scores each transaction against DynamoDB Transactions history, and publishes
# fraud events to the Fraud Notification SQS queue when a threshold is exceeded.
# Java 17 runtime  -  deployed as a fat JAR built from the transaction service.
# 512 MB  -  Java cold start and DynamoDB reads are more memory-intensive than Python.
# 60 s timeout  -  scoring logic involves multiple DynamoDB reads and SQS writes.
resource "aws_lambda_function" "anomaly_detection" {
  function_name = local.lambda_anomaly_name
  role          = var.iam_role_lambda_anomaly_detection_arn

  runtime = "java17"
  handler = "com.scrooge.transaction.lambda.FraudDetectionHandler::handleRequest"

  # Always deploy from S3 (JAR exceeds Lambda's 70 MB direct-upload limit).
  # source_code_hash ignored so teammates without the JAR don't revert the
  # deployed code back to the placeholder on their next apply.
  s3_bucket        = var.s3_sftp_bucket_name
  s3_key           = "lambda-artifacts/anomaly-detection-lambda.jar"
  source_code_hash = try(filebase64sha256(var.lambda_anomaly_detection_jar_path), null)
  publish          = true

  # 60 s  -  Java cold start + multiple DynamoDB reads + SQS write
  timeout     = 60
  memory_size = 512

  reserved_concurrent_executions = var.lambda_reserved_concurrency["anomaly_detection"]
  kms_key_arn                    = var.kms_lambda_arn

  environment {
    variables = {
      ENVIRONMENT                      = var.environment
      DYNAMODB_TABLE_TRANSACTIONS      = var.dynamodb_table_transactions_name
      SQS_QUEUE_FRAUD_NOTIFICATION_URL = aws_sqs_queue.fraud_notification.url
    }
  }

  lifecycle {
    ignore_changes = [source_code_hash]
  }

  depends_on = [aws_cloudwatch_log_group.lambda_anomaly, aws_s3_object.lambda_anomaly_detection_jar]

  tags = {
    Name      = local.lambda_anomaly_name
    Component = "lambda"
  }
}

# =============================================================================
# Lambda Event Source Mappings  -  SQS Triggers
#
# Connects SQS queues to Lambda functions so Lambda polls the queue and
# processes messages in batches. Managed by the Lambda service  -  no additional
# IAM permissions needed beyond what is already on the execution role.
# =============================================================================

# Triggers Logging Lambda when messages arrive on the Logging queue.
# batch_size = 10  -  process up to 10 audit events per invocation to keep
# DynamoDB write costs predictable and invocation duration under 5 s.
resource "aws_lambda_event_source_mapping" "logging_sqs" {
  event_source_arn = aws_sqs_queue.logging.arn
  function_name    = aws_lambda_function.logging.arn
  batch_size       = 10
  enabled          = true
}

# Triggers Fraud AI Explainer Lambda when raw anomaly payloads arrive on fraud_notification.
# batch_size = 1: each alert requires an individual Bedrock call; isolate per-alert failures
# so a Bedrock error on one message does not block others in the same batch.
resource "aws_lambda_event_source_mapping" "fraud_ai_explainer_sqs" {
  event_source_arn        = aws_sqs_queue.fraud_notification.arn
  function_name           = aws_lambda_function.fraud_ai_explainer.arn
  batch_size              = 1
  enabled                 = true
  function_response_types = ["ReportBatchItemFailures"]
}

# Fraud AI Explainer Lambda  -  consumes raw anomaly payloads from fraud_notification queue,
# queries DynamoDB transactions table to resolve agent_id, looks up agent email in users table,
# calls Amazon Bedrock (Claude 3 Haiku) to generate a plain-English risk explanation, and
# forwards a formatted { to, subject, body } payload to the email_notifications queue.
# Deployed directly from source via archive_file  -  no CI/CD step needed; Terraform
# redeploys automatically when handler.py changes (source_code_hash tracks the file).
# No vpc_config: Bedrock and DynamoDB are public endpoints; VPC config would only add cold-start latency.
resource "aws_lambda_function" "fraud_ai_explainer" {
  function_name    = local.lambda_fraud_ai_explainer_name
  role             = var.iam_role_lambda_fraud_ai_explainer_arn
  runtime          = "python3.12"
  handler          = "handler.handler"
  filename         = data.archive_file.lambda_fraud_ai_explainer.output_path
  source_code_hash = data.archive_file.lambda_fraud_ai_explainer.output_base64sha256
  publish          = true

  # 30 s: Bedrock Haiku p99 < 5 s for short prompts; 30 s gives safe headroom
  # within the 180 s fraud_notification visibility window (6 × 30 s rule)
  timeout     = 30
  memory_size = 256 # More memory = more vCPU = faster boto3 client init on cold starts

  reserved_concurrent_executions = var.lambda_reserved_concurrency["fraud_ai_explainer"]
  kms_key_arn                    = var.kms_lambda_arn

  environment {
    variables = {
      ENVIRONMENT                          = var.environment
      SQS_QUEUE_EMAIL_NOTIFICATIONS_URL    = aws_sqs_queue.email_notifications.url
      SQS_QUEUE_FRAUD_PERMANENT_ERRORS_URL = aws_sqs_queue.fraud_permanent_errors.url
      DYNAMODB_TABLE_TRANSACTIONS          = var.dynamodb_table_transactions_name
      DYNAMODB_TABLE_USERS                 = var.dynamodb_table_users_name
    }
  }

  depends_on = [aws_cloudwatch_log_group.lambda_fraud_ai_explainer]

  tags = {
    Name      = local.lambda_fraud_ai_explainer_name
    Component = "lambda"
  }
}


# =============================================================================
# EventBridge Rules
#
# Two rules on the default event bus:
#   1. sftp_schedule  -  time-based; fires on the configured rate/cron expression
#      to trigger the SFTP Fetch Lambda.
#   2. transaction_review  -  content-based; matches events emitted by S3 Ingest
#      Lambda (source=crm.sftp-fetch, detail-type=transaction-for-review) and
#      routes them to the Anomaly Detection Lambda. Note: SFTP Fetch only uploads
#      to S3 now; S3 Ingest is the actual emitter. Source string crm.sftp-fetch is
#      intentionally kept in S3 Ingest Lambda code to match this rule.
# =============================================================================

# Scheduled rule that invokes SFTP Fetch Lambda on a recurring cadence.
# Default: rate(1 hour)  -  override via var.sftp_schedule_expression in tfvars.
resource "aws_cloudwatch_event_rule" "sftp_schedule" {
  name                = "${var.project_name}-${var.environment}-sftp-schedule"
  description         = "Triggers SFTP Fetch Lambda on a recurring schedule to retrieve transaction files"
  schedule_expression = var.sftp_schedule_expression

  tags = {
    Name      = "${var.project_name}-${var.environment}-sftp-schedule"
    Component = "eventbridge"
  }
}

# Content-based rule that routes transaction-for-review events emitted by
# S3 Ingest Lambda to the Anomaly Detection Lambda for fraud scoring.
# S3 Ingest publishes with source=crm.sftp-fetch (kept for rule compatibility).
resource "aws_cloudwatch_event_rule" "transaction_review" {
  name        = "${var.project_name}-${var.environment}-transaction-review"
  description = "Routes transaction-for-review events from S3 Ingest Lambda to Anomaly Detection Lambda"

  event_pattern = jsonencode({
    source      = ["crm.sftp-fetch"]
    detail-type = ["transaction-for-review"]
  })

  tags = {
    Name      = "${var.project_name}-${var.environment}-transaction-review"
    Component = "eventbridge"
  }
}

# Scheduled rule that invokes S3 Ingest Lambda on a recurring cadence to
# process CSV files uploaded by SFTP Fetch Lambda (or any other upload method).
resource "aws_cloudwatch_event_rule" "s3_ingest_schedule" {
  name                = "${var.project_name}-${var.environment}-s3-ingest-schedule"
  description         = "Triggers S3 Ingest Lambda on a recurring schedule to process uploaded transaction files"
  schedule_expression = var.s3_ingest_schedule_expression

  tags = {
    Name      = "${var.project_name}-${var.environment}-s3-ingest-schedule"
    Component = "eventbridge"
  }
}


# =============================================================================
# EventBridge Schema Registry
#
# Documents the structure of custom events published to the default bus.
# Provides schema discovery and SDK code generation for developers.
# NOTE: EventBridge does not natively reject non-conforming events at the bus
# level  -  this is a documentation/discovery control. Runtime payload validation
# must be enforced in the consuming Lambda handler code.
# =============================================================================

resource "aws_schemas_registry" "crm" {
  name        = "${var.project_name}-${var.environment}-event-schemas"
  description = "Schema registry for CRM EventBridge custom events"
}

resource "aws_schemas_schema" "transaction_for_review" {
  name          = "crm.sftp-fetch@TransactionForReview"
  registry_name = aws_schemas_registry.crm.name
  type          = "JSONSchemaDraft4"
  description   = "Schema for transaction-for-review events published by S3 Ingest Lambda to the default bus"

  content = jsonencode({
    "$schema" = "http://json-schema.org/draft-04/schema#"
    title     = "TransactionForReview"
    type      = "object"
    required  = ["source", "detail-type", "detail"]
    properties = {
      source      = { type = "string", enum = ["crm.sftp-fetch"] }
      detail-type = { type = "string", enum = ["transaction-for-review"] }
      detail = {
        type     = "object"
        required = ["transactionId", "clientId", "accountId", "amount"]
        properties = {
          transactionId = { type = "string" }
          clientId      = { type = "string" }
          accountId     = { type = "string" }
          agentId       = { type = "string" }
          type          = { type = "string" }
          amount        = { type = "number" }
          date          = { type = "string" }
          status        = { type = "string" }
          timestamp     = { type = "number" }
          country       = { type = "string" }
        }
      }
    }
  })
}


# =============================================================================
# EventBridge Default Bus Resource Policy
#
# Restricts events:PutEvents on the default bus to only the Lambda execution
# roles that publish custom events. Prevents unauthorised principals in the
# account from injecting events into the fraud detection pipeline.
#
# Publishers (verified via IAM policy + application code audit):
#   - sftp_fetch Lambda role  (IAM permits PutEvents; kept for forward compat)
#   - s3_ingest Lambda role   (actively publishes transaction-for-review events)
#
# NOTE: This policy only controls PutEvents. It does NOT affect scheduled rules
# (managed by EventBridge Scheduler, not PutEvents). AWS services are unaffected.
# =============================================================================

resource "aws_cloudwatch_event_bus_policy" "default" {
  event_bus_name = "default"

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid    = "AllowOnlyAuditedPublishers"
        Effect = "Allow"
        Principal = {
          AWS = [
            var.lambda_sftp_fetch_role_arn,
            var.lambda_s3_ingest_role_arn,
          ]
        }
        Action   = "events:PutEvents"
        Resource = "arn:aws:events:${var.aws_region}:${data.aws_caller_identity.current.account_id}:event-bus/default"
      },
    ]
  })
}


# =============================================================================
# EventBridge Targets
#
# Associates each rule with its Lambda function target. EventBridge requires
# a corresponding aws_lambda_permission (below) so it can invoke the function.
# =============================================================================

# Target: SFTP schedule rule → SFTP Fetch Lambda
resource "aws_cloudwatch_event_target" "sftp_fetch_lambda" {
  rule = aws_cloudwatch_event_rule.sftp_schedule.name
  arn  = aws_lambda_function.sftp_fetch.arn
}

# Target: transaction-review rule → Anomaly Detection Lambda
resource "aws_cloudwatch_event_target" "anomaly_detection_lambda" {
  rule = aws_cloudwatch_event_rule.transaction_review.name
  arn  = aws_lambda_function.anomaly_detection.arn
}

# Target: S3 ingest schedule rule → S3 Ingest Lambda
resource "aws_cloudwatch_event_target" "s3_ingest_lambda" {
  rule = aws_cloudwatch_event_rule.s3_ingest_schedule.name
  arn  = aws_lambda_function.s3_ingest.arn
}


# =============================================================================
# Lambda Resource-Based Permissions  -  EventBridge
#
# Grants EventBridge (events.amazonaws.com) permission to invoke each target
# Lambda function. source_arn scopes the permission to the specific rule ARN,
# preventing other EventBridge rules from invoking these functions (least privilege).
# =============================================================================

# Allows the SFTP schedule EventBridge rule to invoke SFTP Fetch Lambda
resource "aws_lambda_permission" "sftp_fetch_eventbridge" {
  statement_id  = "AllowEventBridgeSFTPSchedule"
  action        = "lambda:InvokeFunction"
  function_name = aws_lambda_function.sftp_fetch.function_name
  principal     = "events.amazonaws.com"
  source_arn    = aws_cloudwatch_event_rule.sftp_schedule.arn
}

# Allows the S3 ingest schedule EventBridge rule to invoke S3 Ingest Lambda
resource "aws_lambda_permission" "s3_ingest_eventbridge" {
  statement_id  = "AllowEventBridgeS3IngestSchedule"
  action        = "lambda:InvokeFunction"
  function_name = aws_lambda_function.s3_ingest.function_name
  principal     = "events.amazonaws.com"
  source_arn    = aws_cloudwatch_event_rule.s3_ingest_schedule.arn
}

# Allows the transaction-review EventBridge rule to invoke Anomaly Detection Lambda
resource "aws_lambda_permission" "anomaly_detection_eventbridge" {
  statement_id  = "AllowEventBridgeTransactionReview"
  action        = "lambda:InvokeFunction"
  function_name = aws_lambda_function.anomaly_detection.function_name
  principal     = "events.amazonaws.com"
  source_arn    = aws_cloudwatch_event_rule.transaction_review.arn
}


# =============================================================================
# DynamoDB Stream Event Source Mappings  -  Phase 10
#
# Connects DynamoDB table streams directly to Lambda functions so Lambda
# processes record change events in near-real-time as they arrive on the stream.
# bisect_batch_on_function_error = true: when a batch fails, Lambda splits it
# in half and retries each half independently  -  prevents a single poison-pill
# record from blocking the entire shard indefinitely.
# =============================================================================

# Transactions stream → Logging Lambda
# Purpose: capture all transaction write events as structured audit entries in
# the DynamoDB Logs table, providing a complete immutable trail of data changes.
resource "aws_lambda_event_source_mapping" "transactions_stream" {
  event_source_arn               = var.dynamodb_stream_transactions_arn
  function_name                  = aws_lambda_function.logging.arn
  starting_position              = "LATEST"
  batch_size                     = 10
  bisect_batch_on_function_error = true
}

# =============================================================================
# Email Notifications Queue
#
# Receives email events from Client Service (and future services) for delivery
# via SES. DLQ captures messages that fail 5 processing attempts so no email
# is silently dropped. SSE-SQS is sufficient  -  email payloads contain
# recipient address + subject + body, not long-lived PII at rest.
# =============================================================================

resource "aws_sqs_queue" "email_notifications_dlq" {
  name = "${local.sqs_queue_email_notifications_name}-dlq"

  message_retention_seconds = 1209600 # 14 days

  sqs_managed_sse_enabled = true

  tags = {
    Name      = "${local.sqs_queue_email_notifications_name}-dlq"
    Component = "sqs"
  }
}

resource "aws_sqs_queue" "email_notifications" {
  name = local.sqs_queue_email_notifications_name

  message_retention_seconds = 345600 # 4 days

  # 60 s visibility timeout = 6× the Email Lambda's 10 s execution timeout
  visibility_timeout_seconds = 60

  sqs_managed_sse_enabled = true

  redrive_policy = jsonencode({
    deadLetterTargetArn = aws_sqs_queue.email_notifications_dlq.arn
    maxReceiveCount     = 5
  })

  tags = {
    Name      = local.sqs_queue_email_notifications_name
    Component = "sqs"
  }
}


# =============================================================================
# Email Lambda  -  Log Group, Function, SQS Trigger
# =============================================================================

resource "aws_cloudwatch_log_group" "lambda_email" {
  name              = local.log_group_lambda_email
  retention_in_days = var.lambda_log_retention_days
  kms_key_id        = var.kms_cloudwatch_arn

  tags = {
    Name      = local.log_group_lambda_email
    Component = "lambda-logs"
  }
}

# Email Lambda  -  triggered by email-notifications SQS queue; sends plain-text
# emails via SES. Python 3.12, entry point matches email-service/src/handler.py.
resource "aws_lambda_function" "email" {
  function_name = local.lambda_email_name
  role          = var.iam_role_lambda_email_arn

  package_type = "Image"
  image_uri    = "${aws_ecr_repository.lambda_email.repository_url}:latest"
  publish      = true

  # 10 s  -  one SES send per record; tight timeout surfaces hangs quickly
  timeout     = 10
  memory_size = 128

  reserved_concurrent_executions = var.lambda_reserved_concurrency["email"]
  kms_key_arn                    = var.kms_lambda_arn

  environment {
    variables = {
      ENVIRONMENT = var.environment
      EMAIL_FROM  = var.ses_sender_email
      SES_REGION  = var.aws_region
    }
  }

  lifecycle {
    ignore_changes = [image_uri]
  }

  depends_on = [aws_cloudwatch_log_group.lambda_email]

  tags = {
    Name      = local.lambda_email_name
    Component = "lambda"
  }
}

# Triggers Email Lambda for each message on the email-notifications queue.
# batch_size = 10  -  each record is one email; process up to 10 per invocation.
# Each failure is caught in-handler (non-fatal), so partial batch success is handled
# at application level rather than requiring ReportBatchItemFailures.
resource "aws_lambda_event_source_mapping" "email_notifications_sqs" {
  event_source_arn = aws_sqs_queue.email_notifications.arn
  function_name    = aws_lambda_function.email.arn
  batch_size       = 10
  enabled          = true
}


# =============================================================================
# Client-Agent Reassignment Queue
#
# Receives AgentDisabledReassignmentEvent from User Lambda when an agent is
# disabled. Client Service polls this queue and redistributes the agent's
# clients among remaining active agents.
# DLQ captures messages that fail 5 processing attempts so no reassignment
# event is silently dropped.
# =============================================================================

resource "aws_sqs_queue" "reassignment_dlq" {
  name = "${local.sqs_queue_reassignment_name}-dlq"

  message_retention_seconds = 1209600 # 14 days

  sqs_managed_sse_enabled = true

  tags = {
    Name      = "${local.sqs_queue_reassignment_name}-dlq"
    Component = "sqs"
  }
}

resource "aws_sqs_queue" "reassignment" {
  name = local.sqs_queue_reassignment_name

  message_retention_seconds  = 345600 # 4 days
  visibility_timeout_seconds = 60

  sqs_managed_sse_enabled = true

  redrive_policy = jsonencode({
    deadLetterTargetArn = aws_sqs_queue.reassignment_dlq.arn
    maxReceiveCount     = 5
  })

  tags = {
    Name      = local.sqs_queue_reassignment_name
    Component = "sqs"
  }
}


# =============================================================================
# ECR Repositories  -  Lambda Container Images
#
# User Lambda and Email Lambda are deployed as container images (not ZIP files).
# MUTABLE tags allow pushing :latest without updating tfvars on every deploy.
# force_delete = true allows repo deletion even when images exist (dev only).
# =============================================================================

resource "aws_ecr_repository" "lambda_user" {
  name                 = "${var.project_name}-${var.environment}-user-lambda-service"
  image_tag_mutability = "MUTABLE"
  force_delete         = true

  image_scanning_configuration {
    scan_on_push = true
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-user-lambda-service"
    Component = "ecr"
  }
}

resource "aws_ecr_repository" "lambda_email" {
  name                 = "${var.project_name}-${var.environment}-email-lambda-service"
  image_tag_mutability = "MUTABLE"
  force_delete         = true

  image_scanning_configuration {
    scan_on_push = true
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-email-lambda-service"
    Component = "ecr"
  }
}


# =============================================================================
# Transaction Outbox Poller Lambda
#
# Runs on a schedule (default: every minute). Scans the transaction_outbox
# DynamoDB table for PENDING entries, publishes their payload to the SQS
# logging queue, then marks them PROCESSED. This is the relay leg of the
# transactional outbox pattern implemented in the transaction service.
#
# Reuses the same fat JAR as sftp_fetch / transaction_query (all Lambda
# handlers share one artifact built from the transaction service).
# Handler: com.scrooge.transaction.outbox.OutboxPollerHandler::handleRequest
# =============================================================================

resource "aws_cloudwatch_log_group" "lambda_outbox_poller" {
  name              = local.log_group_lambda_outbox_poller
  retention_in_days = var.lambda_log_retention_days
  kms_key_id        = var.kms_cloudwatch_arn

  tags = {
    Name      = local.log_group_lambda_outbox_poller
    Component = "lambda-logs"
  }
}

resource "aws_lambda_function" "outbox_poller" {
  function_name = local.lambda_outbox_poller_name
  role          = var.iam_role_lambda_outbox_poller_arn

  runtime = "java17"
  handler = "com.scrooge.transaction.outbox.OutboxPollerHandler::handleRequest"

  # Reuses the same fat JAR as sftp_fetch / transaction_query.
  # To force a re-deploy after a code change, run:
  #   terraform apply -replace=module.serverless.aws_s3_object.lambda_sftp_fetch_jar
  s3_bucket        = var.s3_sftp_bucket_name
  s3_key           = "lambda-artifacts/sftp-fetch-lambda.jar"
  source_code_hash = try(filebase64sha256(var.lambda_sftp_fetch_jar_path), null)
  publish          = true

  timeout     = 60
  memory_size = 512
  kms_key_arn = var.kms_lambda_arn

  environment {
    variables = {
      DYNAMODB_OUTBOX_TABLE_NAME = var.dynamodb_table_transaction_outbox_name
      SQS_QUEUE_LOGGING_URL      = aws_sqs_queue.logging.url
    }
  }

  lifecycle {
    ignore_changes = [source_code_hash]
  }

  depends_on = [aws_cloudwatch_log_group.lambda_outbox_poller, aws_s3_object.lambda_sftp_fetch_jar]

  tags = {
    Name      = local.lambda_outbox_poller_name
    Component = "lambda"
  }
}

resource "aws_cloudwatch_event_rule" "outbox_poller_schedule" {
  name                = "${var.project_name}-${var.environment}-outbox-poller-schedule"
  description         = "Triggers Transaction Outbox Poller Lambda on a recurring schedule to drain PENDING outbox entries"
  schedule_expression = var.outbox_poller_schedule_expression

  tags = {
    Name      = "${var.project_name}-${var.environment}-outbox-poller-schedule"
    Component = "eventbridge"
  }
}

resource "aws_cloudwatch_event_target" "outbox_poller_lambda" {
  rule = aws_cloudwatch_event_rule.outbox_poller_schedule.name
  arn  = aws_lambda_function.outbox_poller.arn
}

resource "aws_lambda_permission" "outbox_poller_eventbridge" {
  statement_id  = "AllowEventBridgeOutboxPollerSchedule"
  action        = "lambda:InvokeFunction"
  function_name = aws_lambda_function.outbox_poller.function_name
  principal     = "events.amazonaws.com"
  source_arn    = aws_cloudwatch_event_rule.outbox_poller_schedule.arn
}


