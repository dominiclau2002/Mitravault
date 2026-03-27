#!/usr/bin/env python3
"""One-time script to seed all users into the real AWS DynamoDB table.

Usage:
  python scripts/seed_prod.py
"""
from datetime import datetime, timezone, timedelta

import boto3
from botocore.exceptions import ClientError

TABLE = "itsa-testing-setup-dev-table-users"
REGION = "ap-southeast-1"
PROFILE = "itsa-g1t2"

NOW = datetime.now(timezone.utc).isoformat()
TTL = int((datetime.now(timezone.utc) + timedelta(days=730)).timestamp())

USERS = [
    # ── ROOT_ADMIN ──────────────────────────────────────────────────────────
    {
        "userId": "00000000-0000-0000-0000-000000000001",
        "email": "root@scrooge.bank",
        "firstName": "Root",
        "lastName": "Admin",
        "role": "ROOT_ADMIN",
    },
    # ── ADMIN group ─────────────────────────────────────────────────────────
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
    # ── AGENT group ─────────────────────────────────────────────────────────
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
    session = boto3.Session(profile_name=PROFILE, region_name=REGION)
    ddb = session.resource("dynamodb")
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
