#!/usr/bin/env python3
"""Seeds the ROOT_ADMIN account (idempotent).

  1. Writes ROOT_ADMIN record directly to DynamoDB local (bypasses API — Cognito
     sub cannot be forced, so we seed DynamoDB directly with a fixed userId).
  2. Creates a matching user in moto-server Cognito + adds to ROOT_ADMIN group.

Run after `docker-compose up` (start.sh calls this automatically).
Can also be run standalone:
  COGNITO_USER_POOL_ID=<pool-id> python scripts/seed_root_admin.py
"""
import os
import sys
from datetime import datetime, timezone, timedelta

import boto3
from botocore.exceptions import ClientError

DYNAMODB_ENDPOINT = os.environ.get("DYNAMODB_ENDPOINT", "http://dynamodb-local:8000")
COGNITO_ENDPOINT = os.environ.get("COGNITO_ENDPOINT", "http://moto-server:5000")
USER_POOL_ID = os.environ.get("COGNITO_USER_POOL_ID", "")
TABLE = os.environ.get("DYNAMODB_TABLE_NAME", "users")
REGION = os.environ.get("AWS_REGION", "us-east-1")

# ROOT_ADMIN_COGNITO_SUB can be set to the real AWS Cognito sub so local DynamoDB
# stays in sync with the real Cognito user. Falls back to fixed ID for integration tests.
ROOT_ADMIN_ID = os.environ.get("ROOT_ADMIN_COGNITO_SUB", "00000000-0000-0000-0000-000000000001")
ROOT_ADMIN_EMAIL = "root@scrooge.bank"


def seed() -> None:
    now = datetime.now(timezone.utc).isoformat()
    ttl = int((datetime.now(timezone.utc) + timedelta(days=730)).timestamp())

    # ── DynamoDB ──────────────────────────────────────────────────────────────
    ddb = boto3.resource(
        "dynamodb",
        region_name=REGION,
        endpoint_url=DYNAMODB_ENDPOINT,
        aws_access_key_id="test",
        aws_secret_access_key="test",
    )
    table = ddb.Table(TABLE)
    try:
        table.put_item(
            Item={
                "userId": ROOT_ADMIN_ID,
                "email": ROOT_ADMIN_EMAIL,
                "firstName": "Root",
                "lastName": "Admin",
                "role": "ROOT_ADMIN",
                "status": "ACTIVE",
                "createdAt": now,
                "updatedAt": now,
                "ttl": ttl,
            },
            ConditionExpression="attribute_not_exists(userId)",  # skip if already seeded
        )
        print(f"[seed] ROOT_ADMIN written to DynamoDB: userId={ROOT_ADMIN_ID}", flush=True)
    except ClientError as e:
        if e.response["Error"]["Code"] == "ConditionalCheckFailedException":
            print("[seed] ROOT_ADMIN already in DynamoDB — skipping.", flush=True)
        else:
            raise

    print("[seed] Done. ROOT_ADMIN DynamoDB record is ready.", flush=True)


if __name__ == "__main__":
    seed()
