import boto3
from src import config

"""
This function creates and returns a boto3 SES (Simple Email Service) client.

  - It always sets region_name from config                                                                       
  - If SES_ENDPOINT is set (e.g., a LocalStack URL for local dev), it adds endpoint_url to point the client at
  that mock endpoint instead of real AWS                                                                         
  - **kwargs unpacks the dict as keyword arguments to boto3.client()                                           
                                                                                                                 
  The pattern allows the same code to work both locally (against LocalStack/moto) and in production (against real
   AWS) just by toggling the config variable.
"""
def _ses_client():
    kwargs = {"region_name": config.SES_REGION}
    if config.SES_ENDPOINT:
        kwargs["endpoint_url"] = config.SES_ENDPOINT
    return boto3.client("ses", **kwargs)


def send_email(to: str, subject: str, body: str) -> None:
    """Send a plain-text email via SES."""
    ses = _ses_client()
    ses.send_email(
        Source=config.EMAIL_FROM,
        Destination={"ToAddresses": [to]},
        Message={
            "Subject": {"Data": subject},
            "Body": {"Text": {"Data": body}},
        },
    )
