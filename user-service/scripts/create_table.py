#!/usr/bin/env python3
"""Creates the 'users' DynamoDB table in DynamoDB local (idempotent)."""
import os
import boto3
from botocore.exceptions import ClientError

ENDPOINT = os.environ.get("DYNAMODB_ENDPOINT", "http://dynamodb-local:8000")
REGION = os.environ.get("AWS_REGION", "us-east-1")
TABLE = os.environ.get("DYNAMODB_TABLE_NAME", "users")


def create_table() -> None:
    client = boto3.client(
        "dynamodb",
        region_name=REGION,
        endpoint_url=ENDPOINT,
        aws_access_key_id="test",
        aws_secret_access_key="test",
    )
    try:
        client.create_table(
            TableName=TABLE,
            KeySchema=[{"AttributeName": "userId", "KeyType": "HASH"}],
            AttributeDefinitions=[
                {"AttributeName": "userId", "AttributeType": "S"},
                {"AttributeName": "email", "AttributeType": "S"},
            ],
            BillingMode="PAY_PER_REQUEST",
            GlobalSecondaryIndexes=[
                {
                    "IndexName": "email-index",
                    "KeySchema": [{"AttributeName": "email", "KeyType": "HASH"}],
                    "Projection": {"ProjectionType": "ALL"},
                }
            ],
        )
        client.update_time_to_live(
            TableName=TABLE,
            TimeToLiveSpecification={"Enabled": True, "AttributeName": "ttl"},
        )
        print(f"[create_table] Table '{TABLE}' created.", flush=True)
    except ClientError as e:
        if e.response["Error"]["Code"] == "ResourceInUseException":
            print(f"[create_table] Table '{TABLE}' already exists — skipping.", flush=True)
        else:
            raise


if __name__ == "__main__":
    create_table()
