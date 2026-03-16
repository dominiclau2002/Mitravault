"""
Creates the SQS queues needed by user-service in LocalStack for local dev.
Runs once on container startup via start.sh.
"""
import boto3
from botocore.exceptions import ClientError

sqs = boto3.client(
    "sqs",
    region_name="us-east-1",
    endpoint_url="http://localstack:4566",
    aws_access_key_id="test",
    aws_secret_access_key="test",
)

QUEUES = ["client-agent-reassignment"]

for name in QUEUES:
    try:
        sqs.create_queue(QueueName=name)
        print(f"[create_sqs_queues] Created queue: {name}", flush=True)
    except ClientError as e:
        if e.response["Error"]["Code"] == "QueueAlreadyExists":
            print(f"[create_sqs_queues] Queue already exists (ok): {name}", flush=True)
        else:
            raise
