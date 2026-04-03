#!/bin/bash
# Creates SQS queues for client-service local dev.
# Runs automatically when LocalStack starts (placed in /etc/localstack/init/ready.d).

awslocal sqs create-queue --queue-name logs --region ap-southeast-1
awslocal sqs create-queue --queue-name logs-dlq --region ap-southeast-1
awslocal sqs create-queue --queue-name client-agent-reassignment --region ap-southeast-1
awslocal sqs create-queue --queue-name email-notifications --region ap-southeast-1

echo "[localstack-init] SQS queues created: logs, logs-dlq, client-agent-reassignment, email-notifications"
