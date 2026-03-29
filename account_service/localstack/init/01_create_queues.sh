#!/bin/sh
set -eu

# Creates the shared SQS logging queue for account-service local dev.
# Runs automatically when LocalStack starts (placed in /etc/localstack/init/ready.d).
# Keep this file with LF line endings — CRLF breaks shebang execution inside the Linux container.

awslocal sqs create-queue --queue-name logs --region ap-southeast-1

echo "[localstack-init] SQS queue created: logs"
