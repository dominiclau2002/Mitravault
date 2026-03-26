#!/bin/sh
set -eu

# This script creates required SQS queues in LocalStack.
# Script runs automatically at localstack startup via the "init" directory.
#
# Important:
# - Keep this file with LF line endings. CRLF breaks shebang execution inside
#   the Linux container and causes queue bootstrap to fail.
# - Queue URLs are looked up dynamically to avoid hostname-dependent assumptions.

get_or_create_queue_url() {
  awslocal sqs create-queue \
    --queue-name "$1" \
    --query "QueueUrl" \
    --output text
}

LOGS_DLQ_URL="$(get_or_create_queue_url "logs-dlq")"
LOGS_DLQ_ARN="$(awslocal sqs get-queue-attributes \
  --queue-url "$LOGS_DLQ_URL" \
  --attribute-names QueueArn \
  --query "Attributes.QueueArn" \
  --output text)"
awslocal sqs create-queue \
  --queue-name "logs" \
  --attributes "{\"RedrivePolicy\":\"{\\\"deadLetterTargetArn\\\":\\\"$LOGS_DLQ_ARN\\\",\\\"maxReceiveCount\\\":\\\"5\\\"}\"}" \
  >/dev/null

REASSIGNMENT_DLQ_URL="$(get_or_create_queue_url "client-agent-reassignment-dlq")"
REASSIGNMENT_DLQ_ARN="$(awslocal sqs get-queue-attributes \
  --queue-url "$REASSIGNMENT_DLQ_URL" \
  --attribute-names QueueArn \
  --query "Attributes.QueueArn" \
  --output text)"
awslocal sqs create-queue \
  --queue-name "client-agent-reassignment" \
  --attributes "{\"RedrivePolicy\":\"{\\\"deadLetterTargetArn\\\":\\\"$REASSIGNMENT_DLQ_ARN\\\",\\\"maxReceiveCount\\\":\\\"5\\\"}\"}" \
  >/dev/null

EMAIL_NOTIFICATIONS_DLQ_URL="$(get_or_create_queue_url "email-notifications-dlq")"
EMAIL_NOTIFICATIONS_DLQ_ARN="$(awslocal sqs get-queue-attributes \
  --queue-url "$EMAIL_NOTIFICATIONS_DLQ_URL" \
  --attribute-names QueueArn \
  --query "Attributes.QueueArn" \
  --output text)"
awslocal sqs create-queue \
  --queue-name "email-notifications" \
  --attributes "{\"RedrivePolicy\":\"{\\\"deadLetterTargetArn\\\":\\\"$EMAIL_NOTIFICATIONS_DLQ_ARN\\\",\\\"maxReceiveCount\\\":\\\"5\\\"}\"}" \
  >/dev/null

awslocal ses verify-email-identity --email-address noreply@scroogebank.com

echo "LocalStack SQS queues ensured: logs, logs-dlq, client-agent-reassignment, client-agent-reassignment-dlq, email-notifications, email-notifications-dlq"
echo "LocalStack SES sender verified: noreply@scroogebank.com"
