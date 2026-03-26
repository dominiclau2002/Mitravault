# =============================================================================
# Data Sources — Externally Managed Secrets
#
# Reads credentials that are seeded manually into Secrets Manager once per
# environment (they originate from external systems, not Terraform-managed
# resources). Any team member with the itsa-g1t2 AWS profile can run
# terraform plan/apply without local env vars — values are fetched from AWS.
#
# One-time setup (run once per environment):
#   aws secretsmanager create-secret \
#     --name "${project_name}/${environment}/sftp/credentials" \
#     --secret-string '{"username":"<user>","password":"<pass>"}' \
#     --kms-key-id alias/aws/secretsmanager \
#     --profile itsa-g1t2 --region ap-southeast-1
# =============================================================================

# Looks up the SFTP credentials secret by name (environment-scoped)
data "aws_secretsmanager_secret" "sftp_credentials" {
  name = "${var.project_name}/${var.environment}/sftp/credentials"
}

# Fetches the current version of the SFTP credentials secret
data "aws_secretsmanager_secret_version" "sftp_credentials" {
  secret_id = data.aws_secretsmanager_secret.sftp_credentials.id
}
# Decoded into local.sftp_secret in locals.tf
