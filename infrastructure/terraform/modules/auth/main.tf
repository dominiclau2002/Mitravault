# =============================================================================
# Auth Module  -  Cognito User Pool, OAuth 2.0 App Client, SES Email Identity
#
# This module must never reference module.security outputs to avoid circular
# dependency. Dependency direction: auth -> security (auth outputs feed into
# security inputs via root main.tf).
#
# Resources: 1 data source, 1 user pool, 1 domain, 1 client, 2 groups, 1 SES identity
# =============================================================================

# -----------------------------------------------------------------------------
# Data source  -  needed for SES ARN construction in outputs
# -----------------------------------------------------------------------------
data "aws_caller_identity" "current" {}

# -----------------------------------------------------------------------------
# Cognito User Pool  -  identity store with MFA enforcement and SRP password security
# -----------------------------------------------------------------------------
resource "aws_cognito_user_pool" "main" {
  name = "${var.project_name}-${var.environment}-user-pool"

  # Staff accounts are provisioned by admins only; disables Hosted UI self-sign-up.
  admin_create_user_config {
    allow_admin_create_user_only = true
  }

  # MFA is required for all users (Admin and Agent staff only  -  clients are not in this pool)
  # Supports both TOTP (authenticator app) and email OTP  -  users choose at setup
  # Temporarily disabled for dev testing — set to "ON" and uncomment both MFA blocks before prod
  mfa_configuration = "OFF"

  # software_token_mfa_configuration {
  #   enabled = true
  # }

  # Email OTP MFA  -  one-time code sent to verified email address as alternative to TOTP
  # Requires email_sending_account = "DEVELOPER" (SES) — AWS blocks email MFA on COGNITO_DEFAULT mailer
  # email_mfa_configuration {
  #   message = "Your CRM verification code is {####}. Do not share this code."
  #   subject = "Your CRM Login Verification Code"
  # }

  # SES email sending  -  required for email MFA; COGNITO_DEFAULT mailer cannot send MFA codes
  # source_arn must reference a verified SES identity; check SES console if email delivery fails
  email_configuration {
    email_sending_account = "DEVELOPER"
    source_arn            = "arn:aws:ses:${var.aws_region}:${data.aws_caller_identity.current.account_id}:identity/${var.ses_sender_email}"
    from_email_address    = var.ses_sender_email
  }

  # Password policy  -  enforced server-side by Cognito using SRP protocol
  password_policy {
    minimum_length                   = 12
    require_lowercase                = true
    require_uppercase                = true
    require_numbers                  = true
    require_symbols                  = true
    temporary_password_validity_days = 7
  }

  # Users sign in with email address (not a separate username)
  username_attributes = ["email"]

  # Auto-verify email on signup (Cognito sends verification code)
  auto_verified_attributes = ["email"]

  # Account recovery: email (primary) + phone (secondary).
  # AWS requires at least one mechanism other than verified_email when email MFA is enabled,
  # to prevent a single-point-of-failure where a compromised email breaks both MFA and recovery.
  account_recovery_setting {
    recovery_mechanism {
      name     = "verified_email"
      priority = 1
    }
    recovery_mechanism {
      name     = "verified_phone_number"
      priority = 2
    }
  }

  # Email attribute  -  required and mutable
  schema {
    name                     = "email"
    attribute_data_type      = "String"
    required                 = true
    mutable                  = true
    developer_only_attribute = false

    string_attribute_constraints {
      min_length = 5
      max_length = 256
    }
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-user-pool"
    Component = "cognito"
  }
}

# -----------------------------------------------------------------------------
# Cognito User Pool Domain  -  hosted UI endpoint for OAuth 2.0 Authorization Code flow
# Domain prefix must be globally unique across all AWS accounts
# -----------------------------------------------------------------------------
resource "aws_cognito_user_pool_domain" "main" {
  domain       = coalesce(var.cognito_domain_prefix, "${var.project_name}-${var.environment}")
  user_pool_id = aws_cognito_user_pool.main.id
}

# -----------------------------------------------------------------------------
# Cognito User Pool Client  -  public client for SPA (PKCE, no client secret)
# -----------------------------------------------------------------------------
resource "aws_cognito_user_pool_client" "main" {
  name         = "${var.project_name}-${var.environment}-app-client"
  user_pool_id = aws_cognito_user_pool.main.id

  # Public client  -  SPA uses PKCE for token exchange, no client secret needed
  generate_secret = false

  # OAuth 2.0 Authorization Code flow with PKCE
  allowed_oauth_flows                  = ["code"]
  allowed_oauth_flows_user_pool_client = true
  allowed_oauth_scopes                 = ["openid", "profile", "email"]
  supported_identity_providers         = ["COGNITO"]

  # Redirect URLs  -  environment-specific (localhost for dev, CloudFront for prod)
  callback_urls = var.callback_urls
  logout_urls   = var.logout_urls

  # Only allow refresh token auth from the SPA client
  # Admin API calls from User Lambda (AdminInitiateAuth) bypass app client
  # explicit_auth_flows  -  these only govern what the SPA client can initiate
  explicit_auth_flows = ["ALLOW_REFRESH_TOKEN_AUTH"]

  # Token validity
  access_token_validity  = 1
  id_token_validity      = 1
  refresh_token_validity = 30

  token_validity_units {
    access_token  = "hours"
    id_token      = "hours"
    refresh_token = "days"
  }

  # Security  -  prevent username enumeration via error messages
  prevent_user_existence_errors = "ENABLED"
}

# -----------------------------------------------------------------------------
# Cognito User Groups  -  RBAC via cognito:groups claim in JWT access tokens
# -----------------------------------------------------------------------------

# ROOT_ADMIN group  -  top-level administrator, manages Admins only
resource "aws_cognito_user_group" "root_admin" {
  name         = "ROOT_ADMIN"
  user_pool_id = aws_cognito_user_pool.main.id
  description  = "Root Administrator  -  manages Admin accounts; cannot be disabled or deleted"
}

# Admin group  -  manages Agents; cannot touch ROOT_ADMIN
resource "aws_cognito_user_group" "admin" {
  name         = "ADMIN"
  user_pool_id = aws_cognito_user_pool.main.id
  description  = "CRM Administrators  -  manages Agent accounts and client operations"
}

# Agent group  -  client management and transaction review access
resource "aws_cognito_user_group" "agent" {
  name         = "AGENT"
  user_pool_id = aws_cognito_user_pool.main.id
  description  = "CRM Agents  -  client management and transaction review access"
}

# -----------------------------------------------------------------------------
# SES Email Identity  -  verified sender for Verification and Notification Lambdas
#
# After first terraform apply, manual email verification is required:
# check the inbox of ses_sender_email and click the verification link.
# Verification and Notification Lambdas cannot send email until this is completed.
# -----------------------------------------------------------------------------
resource "aws_ses_email_identity" "sender" {
  email = var.ses_sender_email
}

# -----------------------------------------------------------------------------
# Cognito User Pool Client  -  k6 load-test client (USER_PASSWORD_AUTH, no hosted UI)
#
# A separate app client is used so the production SPA client is not modified.
# USER_PASSWORD_AUTH allows k6's setup() to obtain tokens directly from the
# Cognito API without a browser-based PKCE flow.
# This client should only be deployed to non-production environments.
# -----------------------------------------------------------------------------
resource "aws_cognito_user_pool_client" "k6_load_test" {
  name         = "${var.project_name}-${var.environment}-k6-load-test"
  user_pool_id = aws_cognito_user_pool.main.id

  generate_secret = false

  # No hosted UI / OAuth flows — direct API auth only
  allowed_oauth_flows_user_pool_client = false

  explicit_auth_flows = [
    "ALLOW_USER_PASSWORD_AUTH",
    "ALLOW_REFRESH_TOKEN_AUTH",
  ]

  access_token_validity  = 1
  id_token_validity      = 1
  refresh_token_validity = 1

  token_validity_units {
    access_token  = "hours"
    id_token      = "hours"
    refresh_token = "days"
  }

  prevent_user_existence_errors = "ENABLED"
}


