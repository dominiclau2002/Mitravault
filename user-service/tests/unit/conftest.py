"""
Shared fixtures for unit tests.

IMPORTANT: DYNAMODB_ENDPOINT must be cleared before tests run.
Inside Docker, docker-compose sets DYNAMODB_ENDPOINT=http://dynamodb-local:8000.
moto cannot intercept boto3 calls sent to a real URL — it only intercepts calls
to AWS standard endpoints. Clearing it forces boto3 to use AWS endpoint
resolution, which moto then intercepts in-process.

user_repo._get_table() reads DYNAMODB_ENDPOINT from os.environ at call time
(not from the cached config module) so this override takes effect immediately.
"""
import os
import pytest
import boto3
from moto import mock_aws

# Force clear — docker-compose sets this; setdefault would not override it
os.environ["DYNAMODB_ENDPOINT"] = ""
os.environ["COGNITO_ENDPOINT"] = ""
os.environ.setdefault("COGNITO_JWKS_URI", "http://localhost:9999/.well-known/jwks.json")
os.environ.setdefault("COGNITO_USER_POOL_ID", "us-east-1_testpool")
os.environ.setdefault("COGNITO_AUDIENCE", "user-service")
os.environ.setdefault("COGNITO_ISSUER_URI", "http://localhost:9999")
os.environ.setdefault("AWS_REGION", "us-east-1")
os.environ.setdefault("DYNAMODB_TABLE_NAME", "users")
os.environ.setdefault("AWS_ACCESS_KEY_ID", "test")
os.environ.setdefault("AWS_SECRET_ACCESS_KEY", "test")
os.environ.setdefault("AWS_DEFAULT_REGION", "us-east-1")


@pytest.fixture
def dynamodb_table():
    """Creates the users table in moto and tears it down after each test."""
    with mock_aws():
        client = boto3.client("dynamodb", region_name="us-east-1")
        client.create_table(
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
        client.update_time_to_live(
            TableName="users",
            TimeToLiveSpecification={"Enabled": True, "AttributeName": "ttl"},
        )
        yield
