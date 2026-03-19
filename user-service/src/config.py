import os
from dotenv import load_dotenv # python package needed to read from .env file and set environment variable

"""
For local Docker — config.py isn't doing much, you're right. Docker-compose sets the env vars directly and the
  code reads them via os.environ.get(...). The defaults in config.py are never hit.                              
                                                                                                                 
  For Lambda (production) — this is where config.py matters. When your Lambda runs on AWS, Terraform sets env    
  vars on the Lambda function. Your code needs to read them somewhere. config.py is that place — it's the single
  file that collects all env vars in one spot so the rest of the code just does import config;                   
  config.DYNAMODB_TABLE_NAME instead of scattering os.environ.get(...) calls everywhere.   
"""
load_dotenv()

DYNAMODB_ENDPOINT: str = os.environ.get("DYNAMODB_ENDPOINT", "http://localhost:8000")
COGNITO_ENDPOINT: str = os.environ.get("COGNITO_ENDPOINT", "http://localhost:5000")
COGNITO_JWKS_URI: str = os.environ.get("COGNITO_JWKS_URI", "http://localhost:9999/.well-known/jwks.json")
COGNITO_USER_POOL_ID: str = os.environ.get("COGNITO_USER_POOL_ID", "local_pool")
COGNITO_AUDIENCE: str = os.environ.get("COGNITO_AUDIENCE", "user-service")
COGNITO_ISSUER_URI: str = os.environ.get("COGNITO_ISSUER_URI", "http://localhost:9999")
COGNITO_SIMULATOR_URL: str = os.environ.get("COGNITO_SIMULATOR_URL", "http://cognito-simulator:9999")
AWS_REGION: str = os.environ.get("AWS_REGION", "ap-southeast-1")
DYNAMODB_TABLE_NAME: str = os.environ.get("DYNAMODB_TABLE_NAME", "users")
CORS_ORIGINS: list[str] = os.environ.get("CORS_ORIGINS", "http://localhost:5173").split(",")
SQS_ENDPOINT: str = os.environ.get("SQS_ENDPOINT", "")
REASSIGNMENT_SQS_QUEUE_URL: str = os.environ.get("REASSIGNMENT_SQS_QUEUE_URL", "")
