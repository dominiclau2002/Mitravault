#!/bin/sh
set -eu

# This script creates the necessary SQS queues (audit log and dead-letter queue) in LocalStack (SQS) for the log.
# Script runs automatically at localstack startup via the "init" directory
awslocal sqs create-queue --queue-name client-audit-log >/dev/null
awslocal sqs create-queue --queue-name client-audit-log-dlq >/dev/null

echo "LocalStack SQS queues ensured: client-audit-log, client-audit-log-dlq"
