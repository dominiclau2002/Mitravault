#!/usr/bin/env python3
"""One-time script to seed existing Cognito users into local DynamoDB.

These users already exist in AWS Cognito but were lost when DynamoDB
restarted (in-memory mode). Run this once after switching to persistent
DynamoDB storage.

Usage (run from inside the user-service directory):
  docker compose exec app python scripts/seed_existing_users.py
"""
import os
from datetime import datetime, timezone, timedelta

import boto3
from botocore.exceptions import ClientError

DYNAMODB_ENDPOINT = os.environ.get("DYNAMODB_ENDPOINT", "http://dynamodb-local:8000")
TABLE = os.environ.get("DYNAMODB_TABLE_NAME", "users")
REGION = os.environ.get("AWS_REGION", "ap-southeast-1")

NOW = datetime.now(timezone.utc).isoformat()
TTL = int((datetime.now(timezone.utc) + timedelta(days=730)).timestamp())

USERS = [
    # ── ADMIN group ────────────────────────────────────────────────────────
    {
        "userId": "592ae5cc-d011-70dc-fa0e-a6fb5ce68e9c",
        "email": "lauweibin77@gmail.com",
        "firstName": "Weibin",
        "lastName": "Lau",
        "role": "ADMIN",
    },
    {
        "userId": "49fad56c-d051-702f-5008-9eb72872c9e6",
        "email": "ing.rw0304@gmail.com",
        "firstName": "Rei",
        "lastName": "wen",
        "role": "ADMIN",
    },
    {
        "userId": "e95a553c-00c1-70b4-b846-53e22d81fd9e",
        "email": "itsascrooge@gmail.com",
        "firstName": "Scrooge",
        "lastName": "Admin",
        "role": "ADMIN",
    },
    # ── AGENT group ────────────────────────────────────────────────────────
    {
        "userId": "790a557c-9051-7001-bae7-db5aca64c8ca",
        "email": "lauhongnge@yahoo.com",
        "firstName": "Hongnge",
        "lastName": "Lau",
        "role": "AGENT",
    },
    {
        "userId": "59da35cc-b041-7083-ca5c-e758ebc22304",
        "email": "itsascrooge+agent@gmail.com",
        "firstName": "Scrooge",
        "lastName": "Agent",
        "role": "AGENT",
    },
]


def seed() -> None:
    ddb = boto3.resource(
        "dynamodb",
        region_name=REGION,
        endpoint_url=DYNAMODB_ENDPOINT,
        aws_access_key_id="test",
        aws_secret_access_key="test",
    )
    table = ddb.Table(TABLE)

    for user in USERS:
        item = {
            "userId": user["userId"],
            "email": user["email"],
            "firstName": user["firstName"],
            "lastName": user["lastName"],
            "role": user["role"],
            "status": "ACTIVE",
            "createdAt": NOW,
            "updatedAt": NOW,
            "ttl": TTL,
        }
        try:
            table.put_item(
                Item=item,
                ConditionExpression="attribute_not_exists(userId)",
            )
            print(f"[seed] Created {user['role']} {user['email']} ({user['userId']})")
        except ClientError as e:
            if e.response["Error"]["Code"] == "ConditionalCheckFailedException":
                print(f"[seed] Already exists — skipping {user['email']}")
            else:
                raise

    print("[seed] Done.")


if __name__ == "__main__":
    seed()
