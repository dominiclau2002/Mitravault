#!/usr/bin/env python3
"""Creates the Cognito user pool + role groups in moto-server (idempotent).

Prints ONLY the pool ID to stdout (no trailing newline) so start.sh can
capture it with POOL_ID=$(python scripts/init_cognito.py).
All diagnostic messages go to stderr.
"""
import os
import sys
import boto3
from botocore.exceptions import ClientError

ENDPOINT = os.environ.get("COGNITO_ENDPOINT", "http://moto-server:5000")
REGION = os.environ.get("AWS_REGION", "us-east-1")
POOL_NAME = "local-pool"

cognito = boto3.client(
    "cognito-idp",
    region_name=REGION,
    endpoint_url=ENDPOINT,
    aws_access_key_id="test",
    aws_secret_access_key="test",
)


def get_or_create_pool() -> str:
    # Return existing pool if already created (idempotent restarts)
    pools = cognito.list_user_pools(MaxResults=60)
    for pool in pools.get("UserPools", []):
        if pool["Name"] == POOL_NAME:
            pool_id: str = pool["Id"]
            print(f"[init_cognito] Existing pool '{POOL_NAME}': {pool_id}", file=sys.stderr)
            return pool_id

    # Create new pool
    response = cognito.create_user_pool(PoolName=POOL_NAME)
    pool_id = response["UserPool"]["Id"]
    print(f"[init_cognito] Created pool '{POOL_NAME}': {pool_id}", file=sys.stderr)

    for group in ["AGENT", "ADMIN", "ROOT_ADMIN"]:
        try:
            cognito.create_group(GroupName=group, UserPoolId=pool_id)
            print(f"[init_cognito] Created group '{group}'", file=sys.stderr)
        except ClientError:
            pass  # group already exists

    return pool_id


if __name__ == "__main__":
    pool_id = get_or_create_pool()
    # Print pool ID to stdout only — captured by start.sh
    print(pool_id, end="", flush=True)
