"""
Shared fixtures for email-service unit tests.

SES_ENDPOINT must be cleared before tests run so moto can intercept boto3
calls. If it points to a real URL, moto cannot intercept them.
"""
import os
import boto3
import pytest
from moto import mock_aws

# Force clear — any Docker env vars would point to real endpoints that moto
# cannot intercept. Clearing forces boto3 to use standard AWS endpoint
# resolution, which moto then intercepts in-process.
os.environ["SES_ENDPOINT"] = ""
os.environ.setdefault("SES_REGION", "us-east-1")
os.environ.setdefault("EMAIL_FROM", "noreply@scroogebank.com")
os.environ.setdefault("AWS_ACCESS_KEY_ID", "test")
os.environ.setdefault("AWS_SECRET_ACCESS_KEY", "test")
os.environ.setdefault("AWS_DEFAULT_REGION", "us-east-1")


@pytest.fixture
def ses():
    """
    Starts moto SES mock and verifies the sender address.
    Tears down after each test.
    """
    with mock_aws():
        client = boto3.client("ses", region_name="us-east-1")
        client.verify_email_address(EmailAddress="noreply@scroogebank.com")
        yield client
