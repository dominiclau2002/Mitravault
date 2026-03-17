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

# Fixed values — hardcoded so integration tests can reference ROOT_ADMIN_ID
ROOT_ADMIN_ID = "00000000-0000-0000-0000-000000000001"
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

    # ── Cognito (moto-server) ─────────────────────────────────────────────────
    if not USER_POOL_ID:
        print("[seed] COGNITO_USER_POOL_ID not set — skipping Cognito seed.", file=sys.stderr)
        return

    cognito = boto3.client(
        "cognito-idp",
        region_name=REGION,
        endpoint_url=COGNITO_ENDPOINT,
        aws_access_key_id="test",
        aws_secret_access_key="test",
    )
    try:
        cognito.admin_create_user(
            UserPoolId=USER_POOL_ID,
            Username=ROOT_ADMIN_EMAIL,
            UserAttributes=[
                {"Name": "email", "Value": ROOT_ADMIN_EMAIL},
                {"Name": "email_verified", "Value": "true"},
            ],
            MessageAction="SUPPRESS",
        )
        cognito.admin_add_user_to_group(
            UserPoolId=USER_POOL_ID,
            Username=ROOT_ADMIN_EMAIL,
            GroupName="ROOT_ADMIN",
        )
        print(
            f"[seed] ROOT_ADMIN created in Cognito pool {USER_POOL_ID}: {ROOT_ADMIN_EMAIL}",
            flush=True,
        )
    except ClientError as e:
        if e.response["Error"]["Code"] == "UsernameExistsException":
            print("[seed] ROOT_ADMIN already in Cognito — skipping.", flush=True)
        else:
            raise

    print(
        f"\n[seed] Done. Use this token to test:\n"
        f"  curl 'http://localhost:9999/token"
        f"?user={ROOT_ADMIN_ID}&groups=ROOT_ADMIN&aud=user-service'\n",
        flush=True,
    )


if __name__ == "__main__":
    seed()
