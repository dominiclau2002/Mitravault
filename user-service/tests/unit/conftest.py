"""
Shared fixtures for unit tests.

IMPORTANT: DYNAMODB_ENDPOINT and COGNITO_ENDPOINT must be cleared before tests run.
Inside Docker, docker-compose sets these to real container URLs.
moto cannot intercept boto3 calls sent to a real URL — it only intercepts calls
to AWS standard endpoints. Clearing them forces boto3 to use AWS endpoint
resolution, which moto then intercepts in-process.
"""
import os
import pytest
import boto3
from moto import mock_aws

# Force clear — docker-compose sets these; setdefault would not override them
os.environ["DYNAMODB_ENDPOINT"] = ""
os.environ["COGNITO_ENDPOINT"] = ""
# Force region to us-east-1 so moto table creation and _get_table() use the same
# region. Inside Docker, AWS_REGION=ap-southeast-1 would cause a mismatch.
os.environ["AWS_REGION"] = "us-east-1"
os.environ["AWS_DEFAULT_REGION"] = "us-east-1"
os.environ.setdefault("COGNITO_JWKS_URI", "http://localhost:9999/.well-known/jwks.json")
os.environ.setdefault("COGNITO_AUDIENCE", "user-service")
os.environ.setdefault("COGNITO_ISSUER_URI", "http://localhost:9999")
os.environ.setdefault("DYNAMODB_TABLE_NAME", "users")
os.environ.setdefault("AWS_ACCESS_KEY_ID", "test")
os.environ.setdefault("AWS_SECRET_ACCESS_KEY", "test")


@pytest.fixture
def dynamodb_table():
    """
    Creates the users table and a Cognito user pool + role groups in moto,
    then tears everything down after each test.

    Both DynamoDB and Cognito are mocked via mock_aws() so user_service.py's
    boto3 calls (admin_create_user, admin_add_user_to_group, etc.) are
    intercepted in-process — no Docker or real AWS needed.
    """
    with mock_aws():
        # ── DynamoDB ──────────────────────────────────────────────────────────
        ddb_client = boto3.client("dynamodb", region_name="us-east-1")
        ddb_client.create_table(
            TableName="users",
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
        ddb_client.update_time_to_live(
            TableName="users",
            TimeToLiveSpecification={"Enabled": True, "AttributeName": "ttl"},
        )

        # ── Cognito ───────────────────────────────────────────────────────────
        # Create a user pool in moto; moto generates the pool ID.
        # Override COGNITO_USER_POOL_ID so user_service._get_pool_id() reads
        # the correct ID at call time (not from the stale config module value).
        cognito_client = boto3.client("cognito-idp", region_name="us-east-1")
        pool_response = cognito_client.create_user_pool(PoolName="test-pool")
        pool_id: str = pool_response["UserPool"]["Id"]
        os.environ["COGNITO_USER_POOL_ID"] = pool_id

        for group in ["AGENT", "ADMIN", "ROOT_ADMIN"]:
            cognito_client.create_group(GroupName=group, UserPoolId=pool_id)

        yield

        # Restore env so the override does not leak between test sessions
        os.environ.pop("COGNITO_USER_POOL_ID", None)
