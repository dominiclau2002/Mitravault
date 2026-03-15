#!/bin/sh
set -eu

# This script creates required SQS queues in LocalStack.
# Script runs automatically at localstack startup via the "init" directory.
awslocal sqs create-queue --queue-name logs-dlq >/dev/null
LOGS_DLQ_ARN=$(awslocal sqs get-queue-attributes \
  --queue-url "http://localhost:4566/000000000000/logs-dlq" \
  --attribute-names QueueArn \
  --query "Attributes.QueueArn" \
  --output text)
awslocal sqs create-queue --queue-name logs \
  --attributes "{\"RedrivePolicy\":\"{\\\"deadLetterTargetArn\\\":\\\"$LOGS_DLQ_ARN\\\",\\\"maxReceiveCount\\\":\\\"5\\\"}\"}" \
  >/dev/null

awslocal sqs create-queue --queue-name client-agent-reassignment-dlq >/dev/null
REASSIGNMENT_DLQ_ARN=$(awslocal sqs get-queue-attributes \
  --queue-url "http://localhost:4566/000000000000/client-agent-reassignment-dlq" \
  --attribute-names QueueArn \
  --query "Attributes.QueueArn" \
  --output text)
awslocal sqs create-queue --queue-name client-agent-reassignment \
  --attributes "{\"RedrivePolicy\":\"{\\\"deadLetterTargetArn\\\":\\\"$REASSIGNMENT_DLQ_ARN\\\",\\\"maxReceiveCount\\\":\\\"5\\\"}\"}" \
  >/dev/null

echo "LocalStack SQS queues ensured: logs, logs-dlq, client-agent-reassignment, client-agent-reassignment-dlq"


