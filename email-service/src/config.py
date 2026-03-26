import os
from dotenv import load_dotenv

load_dotenv()

SES_ENDPOINT: str = os.environ.get("SES_ENDPOINT", "")
SES_REGION: str = os.environ.get("SES_REGION", "ap-southeast-1")
EMAIL_FROM: str = os.environ.get("EMAIL_FROM", "noreply@scroogebank.com")
