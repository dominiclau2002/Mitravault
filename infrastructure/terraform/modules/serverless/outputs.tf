# =============================================================================
# Serverless Module  -  Outputs
#
# Exposes SQS queue URLs and ARNs (needed by root outputs.tf and compute module
# to populate SQS_QUEUE_LOGGING_URL in ECS task env vars), Lambda ARNs (for
# reference and potential cross-module invocation permissions), and EventBridge
# rule ARNs (for monitoring and Phase 10 CloudWatch alarms).
# =============================================================================


# =============================================================================
# SQS Queues
# =============================================================================

output "sqs_queue_logging_url" {
  description = "URL of the Logging SQS queue  -  injected into ECS task env var SQS_QUEUE_LOGGING_URL"
  value       = aws_sqs_queue.logging.url
}

output "sqs_queue_logging_arn" {
  description = "ARN of the Logging SQS queue"
  value       = aws_sqs_queue.logging.arn
}

output "sqs_queue_logging_dlq_name" {
  description = "Logging SQS dead-letter queue name  -  used as CloudWatch alarm QueueName dimension"
  value       = aws_sqs_queue.logging_dlq.name
}

output "sqs_queue_logging_dlq_arn" {
  description = "ARN of the Logging SQS dead-letter queue"
  value       = aws_sqs_queue.logging_dlq.arn
}

output "sqs_queue_fraud_notification_url" {
  description = "URL of the Fraud Notification SQS queue  -  injected into Anomaly Detection Lambda env var"
  value       = aws_sqs_queue.fraud_notification.url
}

output "sqs_queue_fraud_notification_arn" {
  description = "ARN of the Fraud Notification SQS queue"
  value       = aws_sqs_queue.fraud_notification.arn
}

output "sqs_queue_fraud_notification_dlq_arn" {
  description = "ARN of the Fraud Notification dead-letter queue"
  value       = aws_sqs_queue.fraud_notification_dlq.arn
}

output "sqs_queue_fraud_notification_dlq_url" {
  description = "URL of the Fraud Notification DLQ — use with AWS Console or StartMessageMoveTask troubleshooting"
  value       = aws_sqs_queue.fraud_notification_dlq.url
}

output "sqs_queue_fraud_permanent_errors_arn" {
  description = "ARN of the Fraud Permanent Errors queue — receives unrecoverable fraud alert processing failures"
  value       = aws_sqs_queue.fraud_permanent_errors.arn
}

output "sqs_fraud_permanent_errors_name" {
  description = "Fraud Permanent Errors queue name — used as CloudWatch alarm QueueName dimension"
  value       = aws_sqs_queue.fraud_permanent_errors.name
}

output "sqs_queue_email_notifications_url" {
  description = "URL of the Email Notifications SQS queue  -  injected into Client Service ECS task env var EMAIL_SQS_QUEUE_URL"
  value       = aws_sqs_queue.email_notifications.url
}

output "sqs_queue_email_notifications_arn" {
  description = "ARN of the Email Notifications SQS queue"
  value       = aws_sqs_queue.email_notifications.arn
}

output "sqs_queue_reassignment_url" {
  description = "URL of the Client-Agent Reassignment SQS queue  -  injected into Client Service ECS task env var REASSIGNMENT_SQS_QUEUE_URL"
  value       = aws_sqs_queue.reassignment.url
}

output "sqs_queue_reassignment_arn" {
  description = "ARN of the Client-Agent Reassignment SQS queue"
  value       = aws_sqs_queue.reassignment.arn
}


# =============================================================================
# Lambda Function ARNs
# =============================================================================

output "lambda_verification_arn" {
  description = "ARN of the Verification Lambda function"
  value       = aws_lambda_function.verification.arn
}

output "lambda_logging_arn" {
  description = "ARN of the Logging Lambda function"
  value       = aws_lambda_function.logging.arn
}

output "lambda_user_arn" {
  description = "ARN of the User Lambda function"
  value       = aws_lambda_function.user.arn
}

output "lambda_sftp_fetch_arn" {
  description = "ARN of the SFTP Fetch Lambda function"
  value       = aws_lambda_function.sftp_fetch.arn
}

output "lambda_s3_ingest_arn" {
  description = "ARN of the S3 Ingest Lambda function"
  value       = aws_lambda_function.s3_ingest.arn
}

output "lambda_anomaly_detection_arn" {
  description = "ARN of the Anomaly Detection Lambda function"
  value       = aws_lambda_function.anomaly_detection.arn
}

output "lambda_email_arn" {
  description = "ARN of the Email Lambda function"
  value       = aws_lambda_function.email.arn
}

output "lambda_transaction_query_arn" {
  description = "ARN of the Transaction Query Lambda function  -  registered as ALB Lambda target for /api/transactions/*"
  value       = aws_lambda_function.transaction_query.arn
}

output "lambda_audit_query_arn" {
  description = "ARN of the Audit Query Lambda function  -  registered as ALB Lambda target for /api/logs/* and /api/clients/*/activity"
  value       = aws_lambda_function.audit_query.arn
}


# =============================================================================
# EventBridge Rules
# =============================================================================

output "eventbridge_sftp_schedule_arn" {
  description = "ARN of the SFTP schedule EventBridge rule"
  value       = aws_cloudwatch_event_rule.sftp_schedule.arn
}

output "eventbridge_s3_ingest_schedule_arn" {
  description = "ARN of the S3 Ingest schedule EventBridge rule"
  value       = aws_cloudwatch_event_rule.s3_ingest_schedule.arn
}

output "eventbridge_transaction_review_arn" {
  description = "ARN of the transaction-review EventBridge rule"
  value       = aws_cloudwatch_event_rule.transaction_review.arn
}


# =============================================================================
# Phase 10  -  Function Names (needed by monitoring module alarm dimensions)
# =============================================================================

output "lambda_verification_function_name" {
  description = "Verification Lambda function name  -  used as CloudWatch alarm FunctionName dimension"
  value       = aws_lambda_function.verification.function_name
}

output "lambda_anomaly_detection_function_name" {
  description = "Anomaly Detection Lambda function name  -  used as CloudWatch alarm FunctionName dimension"
  value       = aws_lambda_function.anomaly_detection.function_name
}

output "lambda_logging_function_name" {
  description = "Logging Lambda function name  -  used as CloudWatch alarm FunctionName dimension"
  value       = aws_lambda_function.logging.function_name
}

output "lambda_s3_ingest_function_name" {
  description = "S3 Ingest Lambda function name  -  used as CloudWatch alarm FunctionName dimension"
  value       = aws_lambda_function.s3_ingest.function_name
}

output "lambda_fraud_ai_explainer_function_name" {
  description = "Fraud AI Explainer Lambda function name  -  used as CloudWatch alarm FunctionName dimension"
  value       = aws_lambda_function.fraud_ai_explainer.function_name
}

output "lambda_user_function_name" {
  description = "User Lambda function name  -  used as CloudWatch alarm FunctionName dimension"
  value       = aws_lambda_function.user.function_name
}

output "lambda_sftp_fetch_function_name" {
  description = "SFTP Fetch Lambda function name  -  used as CloudWatch alarm FunctionName dimension"
  value       = aws_lambda_function.sftp_fetch.function_name
}

output "lambda_email_function_name" {
  description = "Email Lambda function name  -  used as CloudWatch alarm FunctionName dimension"
  value       = aws_lambda_function.email.function_name
}

output "sqs_fraud_notification_queue_name" {
  description = "Fraud Notification SQS queue name  -  used as CloudWatch alarm QueueName dimension"
  value       = aws_sqs_queue.fraud_notification.name
}

output "sqs_fraud_notification_dlq_name" {
  description = "Fraud Notification dead-letter queue name  -  used as CloudWatch alarm QueueName dimension"
  value       = aws_sqs_queue.fraud_notification_dlq.name
}
