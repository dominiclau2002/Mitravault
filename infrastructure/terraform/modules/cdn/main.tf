# =============================================================================
# CDN Module
#
# Contains: CloudFront Origin Access Control (OAC), WAF Web ACL (CLOUDFRONT
# scope  -  must be in us-east-1), CloudFront distribution (dual-origin: S3
# static frontend + ALB API), S3 bucket policy granting OAC read access,
# and optional Route 53 alias records when a custom domain is provided.
#
# Provider aliases required:
#   aws            -  default provider (ap-southeast-1) for S3 bucket policy + Route 53
#   aws.us_east_1  -  WAF Web ACL scope=CLOUDFRONT must be created in us-east-1
#
# Architecture: CloudFront sits in front of both the React SPA (S3) and the
# backend API (ALB). Path-based routing: /api/* → ALB, default → S3.
# WAF protects against common exploits, SQLi, known bad inputs, and rate abuse.
# SPA routing: S3 returns 403 for missing objects in private buckets (not 404),
# so both 403 and 404 are mapped to /index.html for client-side routing.
# =============================================================================

terraform {
  required_providers {
    aws = {
      source                = "hashicorp/aws"
      version               = "~> 5.40"
      configuration_aliases = [aws.us_east_1]
    }
  }
}


# =============================================================================
# CloudFront Origin Access Control
#
# OAC replaces the legacy Origin Access Identity (OAI). It signs requests from
# CloudFront to S3 using SigV4, allowing S3 to validate that requests originate
# from this specific distribution and reject direct S3 URL access.
# =============================================================================

locals {
  cloudfront_logs_bucket_name = "${var.project_name}-${var.environment}-bucket-cf-logs"
}


# =============================================================================
# CloudFront Access Logs S3 Bucket  -  CKV_AWS_86
#
# CloudFront delivers access logs to an S3 bucket. Log delivery uses the
# S3 Log Delivery group (a canned ACL), which requires:
#   - BucketOwnerPreferred ownership controls (enables ACL usage)
#   - log-delivery-write canned ACL (grants the Log Delivery group write access)
#
# block_public_acls = true is safe here  -  the log-delivery-write ACL grants
# access to the S3 Log Delivery group (NOT AllUsers/AuthenticatedUsers), so
# it is not considered a public ACL and is not blocked.
#
# CloudFront log delivery does NOT support KMS  -  bucket must use AES256.
# The bucket uses the default provider (ap-southeast-1); CloudFront delivers
# logs to any region.
# =============================================================================

resource "aws_s3_bucket" "cloudfront_logs" {
  bucket = local.cloudfront_logs_bucket_name

  tags = {
    Name      = local.cloudfront_logs_bucket_name
    Component = "cloudfront-logs"
  }
}

# CloudFront log delivery does NOT support KMS  -  must use AES256
resource "aws_s3_bucket_server_side_encryption_configuration" "cloudfront_logs" {
  bucket = aws_s3_bucket.cloudfront_logs.id

  rule {
    apply_server_side_encryption_by_default {
      sse_algorithm = "AES256"
    }
  }
}

resource "aws_s3_bucket_public_access_block" "cloudfront_logs" {
  bucket = aws_s3_bucket.cloudfront_logs.id

  # block_public_acls = true is safe: log-delivery-write is NOT a public ACL
  # (it grants to S3 Log Delivery group, not AllUsers/AuthenticatedUsers)
  block_public_acls       = true
  ignore_public_acls      = true
  block_public_policy     = true
  restrict_public_buckets = true
}

# BucketOwnerPreferred required to enable ACL usage (needed for log-delivery-write)
resource "aws_s3_bucket_ownership_controls" "cloudfront_logs" {
  bucket = aws_s3_bucket.cloudfront_logs.id

  rule {
    object_ownership = "BucketOwnerPreferred"
  }
}

# log-delivery-write canned ACL grants S3 Log Delivery group write access
# depends_on ensures ownership controls are applied before the ACL is set
resource "aws_s3_bucket_acl" "cloudfront_logs" {
  bucket = aws_s3_bucket.cloudfront_logs.id
  acl    = "log-delivery-write"

  depends_on = [aws_s3_bucket_ownership_controls.cloudfront_logs]
}

# Expire CloudFront logs after 90 days  -  operational data, shorter than audit logs
resource "aws_s3_bucket_lifecycle_configuration" "cloudfront_logs" {
  bucket = aws_s3_bucket.cloudfront_logs.id

  rule {
    id     = "expire-cloudfront-logs"
    status = "Enabled"

    filter {} # Empty filter = apply to all objects in the bucket

    expiration {
      days = 90
    }

    # CKV_AWS_300: abort incomplete multipart uploads after 7 days
    abort_incomplete_multipart_upload {
      days_after_initiation = 7
    }
  }
}


resource "aws_cloudfront_origin_access_control" "frontend" {
  name                              = "${var.project_name}-${var.environment}-oac-frontend"
  description                       = "OAC for CRM frontend S3 bucket  -  restricts S3 access to this CloudFront distribution only via SigV4 signing"
  origin_access_control_origin_type = "s3"
  signing_behavior                  = "always" # Sign every request; never pass unsigned requests to S3
  signing_protocol                  = "sigv4"
}


# =============================================================================
# HP-04: Perimeter Firewall Risk Acceptance
#
# Accepted by:  Scrooge Global Bank CRM Project (CS301 G1T2)
# Date:         2026-04-01
# Review date:  2026-10-01 (before customer-data production go-live)
#
# Controls NOT implemented:
#   • AWS Network Firewall — stateful deep-packet-inspection and east-west flow
#     controls. Deferred because:
#       - NACL tier (HP-01) provides stateless subnet boundary enforcement
#       - SG-to-SG micro-segmentation already enforces least-privilege flows
#       - ALB SG restricts ingress exclusively to the CloudFront managed prefix
#         list (pl-31a34658), blocking all direct ALB access that would bypass WAF
#     Re-evaluate when east-west lateral movement from a compromised Fargate
#     task is assessed as in-scope threat (i.e., pre-production hardening).
#
#   • AWS Shield Advanced — DDoS response team + cost-of-attack financial
#     protection. Shield Standard (included) covers volumetric L3/L4 DDoS.
#     Advanced is disproportionate for a staging/educational environment.
#     Re-evaluate before processing live customer PII in production.
#
# Compensating controls in place:
#   1. CloudFront WAF Web ACL (below): AWSManagedRulesCommonRuleSet,
#      KnownBadInputsRuleSet, SQLiRuleSet, IP rate-limit (2000 req/5 min).
#   2. ALB SG restricts ingress to CloudFront prefix list only.
#   3. NACL tiered controls (HP-01) on all three subnet classes.
#   4. All services on private subnets; no direct internet exposure.
#
# Residual risk: LOW for staging. MEDIUM for production — re-evaluate above.
# =============================================================================


# =============================================================================
# WAF Web ACL  -  CloudFront Scope
#
# Must be created in us-east-1 (provider = aws.us_east_1)  -  CloudFront WAF
# associations only support Web ACLs in us-east-1, regardless of the
# CloudFront distribution's region. Using the default ap-southeast-1 provider
# here is a hard API error.
#
# Rules:
#   Priority 10: AWS Common Rule Set  -  blocks known exploit patterns (XSS, RFI, etc.)
#   Priority 20: Known Bad Inputs    -  blocks Log4Shell, Spring4Shell, etc.
#   Priority 30: SQL Injection       -  blocks SQLi patterns in request components
#   Priority 40: IP Rate Limit       -  blocks IPs exceeding 2000 req/5min window
#
# Managed rule groups use override_action { none {} } (not action {})  -  they
# have their own built-in actions per rule; override_action overrides those.
# Rate-based rules use action { block {} } since they are custom (not managed).
# =============================================================================

resource "aws_wafv2_web_acl" "cloudfront" {
  provider    = aws.us_east_1
  name        = "${var.project_name}-${var.environment}-waf-cloudfront"
  description = "WAF Web ACL protecting CRM CloudFront distribution  -  Common rules, Known bad inputs, SQLi, IP rate limiting"
  scope       = "CLOUDFRONT" # Must match provider region (us-east-1)

  default_action {
    allow {
      # Allow by default; individual rules below block specific threats
    }
  }

  # Priority 10: AWS Common Rule Set  -  blocks OWASP Top 10 patterns
  rule {
    name     = "AWSManagedRulesCommonRuleSet"
    priority = 10

    override_action {
      none {} # Respect per-rule actions within the managed group
    }

    statement {
      managed_rule_group_statement {
        vendor_name = "AWS"
        name        = "AWSManagedRulesCommonRuleSet"
      }
    }

    visibility_config {
      cloudwatch_metrics_enabled = true
      metric_name                = "AWSManagedRulesCommonRuleSet"
      sampled_requests_enabled   = true
    }
  }

  # Priority 20: Known Bad Inputs  -  blocks Log4Shell, SSRF, Spring4Shell probes
  rule {
    name     = "AWSManagedRulesKnownBadInputsRuleSet"
    priority = 20

    override_action {
      none {}
    }

    statement {
      managed_rule_group_statement {
        vendor_name = "AWS"
        name        = "AWSManagedRulesKnownBadInputsRuleSet"
      }
    }

    visibility_config {
      cloudwatch_metrics_enabled = true
      metric_name                = "AWSManagedRulesKnownBadInputsRuleSet"
      sampled_requests_enabled   = true
    }
  }

  # Priority 30: SQL Injection  -  blocks SQLi patterns in URI, query strings, body
  rule {
    name     = "AWSManagedRulesSQLiRuleSet"
    priority = 30

    override_action {
      none {}
    }

    statement {
      managed_rule_group_statement {
        vendor_name = "AWS"
        name        = "AWSManagedRulesSQLiRuleSet"
      }
    }

    visibility_config {
      cloudwatch_metrics_enabled = true
      metric_name                = "AWSManagedRulesSQLiRuleSet"
      sampled_requests_enabled   = true
    }
  }

  # Priority 40: IP Rate Limit  -  blocks IPs sending more than 10000 requests per 5-minute window.
  # Limit set to support 100 concurrent users from a single NAT GW IP:
  #   100 VUs × worst-case 1 req/s × 300s (5 min) = 30000, but realistic throughput
  #   (5–15s per iteration) peaks at ~6000 req/5min. 10000 provides headroom.
  # Custom rule (not managed), so uses action { block {} } rather than override_action
  rule {
    name     = "IPRateLimit"
    priority = 40

    action {
      block {}
    }

    statement {
      rate_based_statement {
        limit              = 10000
        aggregate_key_type = "IP"
      }
    }

    visibility_config {
      cloudwatch_metrics_enabled = true
      metric_name                = "IPRateLimit"
      sampled_requests_enabled   = true
    }
  }

  visibility_config {
    cloudwatch_metrics_enabled = true
    metric_name                = "${var.project_name}-${var.environment}-waf-cloudfront"
    sampled_requests_enabled   = true
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-waf-cloudfront"
    Component = "waf"
  }
}


# =============================================================================
# WAF Web ACL Logging  -  CKV2_AWS_31
#
# WAF CLOUDFRONT-scoped resources must be in us-east-1. Both the log group and
# the logging configuration use provider = aws.us_east_1.
#
# WAF log group name MUST start with "aws-waf-logs-"  -  AWS hard requirement;
# any other prefix is rejected by the WAF API at apply time.
#
# No KMS on this log group: the existing kms_cloudwatch_arn key lives in
# ap-southeast-1 and cannot encrypt a log group in us-east-1. A dedicated
# us-east-1 KMS key would be required for at-rest encryption  -  deferred.
# =============================================================================

# WAF logging resources removed: SCP p-88ezx8iz on the AWS Organization explicitly
# denies logs:CreateLogGroup in us-east-1 for this account. WAF (scope=CLOUDFRONT)
# requires its log group in us-east-1. The WebACL itself is fully operational.
# Revisit when org admin adds a us-east-1 / aws-waf-logs-* exception to the SCP.


# =============================================================================
# CloudFront Function  -  SPA Client-Side Routing
#
# Rewrites requests for SPA routes (paths without a file extension) to
# /index.html at the viewer-request stage, before CloudFront contacts S3.
# This replaces the custom_error_response 403/404 → 200 pattern, which was
# a distribution-wide intercept that also swallowed real API errors from the
# ALB origin, breaking frontend error handling.
#
# Logic: if the last path segment contains a "." it is treated as a static
# asset (e.g. main.abc123.js, favicon.ico) and passed through unchanged.
# All other paths (React Router routes) are rewritten to /index.html.
# =============================================================================

resource "aws_cloudfront_function" "spa_router" {
  name    = "${var.project_name}-${var.environment}-fn-spa-router"
  runtime = "cloudfront-js-2.0"
  comment = "Rewrites SPA routes to /index.html before S3 origin; replaces custom_error_response pattern"
  publish = true

  code = <<-EOF
    function handler(event) {
      var uri = event.request.uri;
      // Pass through static assets (any final path segment containing a dot)
      if (uri.split('/').pop().includes('.')) {
        return event.request;
      }
      // Rewrite all SPA routes to index.html for React Router
      event.request.uri = '/index.html';
      return event.request;
    }
  EOF
}


# =============================================================================
# CloudFront Distribution
#
# Dual-origin setup:
#   s3-frontend: serves the React SPA static assets from the private S3 bucket
#     via OAC (SigV4 signed requests).
#   alb-api: proxies /api/* requests to the ALB. Uses http-only when no custom
#     domain is configured, https-only when a domain (and ALB HTTPS listener)
#     is set up.
#
# Cache behaviour:
#   Default (→ S3): CachingOptimized managed policy  -  caches all S3 responses;
#     assets should be fingerprinted (e.g. main.abc123.js) for cache busting.
#   /api/* (→ ALB): CachingDisabled + AllViewerExceptHostHeader  -  no caching
#     for API responses; passes all headers except Host to the ALB (Host header
#     from CloudFront edge would cause ALB routing issues).
#
# SPA routing: A CloudFront Function (spa_router) rewrites dot-free paths to
#   /index.html at viewer-request before S3 is contacted. This avoids the
#   custom_error_response pattern which was distribution-wide and swallowed
#   real API 403/404 errors from the ALB origin.
# =============================================================================

# =============================================================================
# CloudFront Response Headers Policy  -  Security Headers
#
# Attaches OWASP-recommended security headers to all CloudFront responses.
# HSTS forces browsers to use HTTPS for subsequent requests.
# X-Frame-Options prevents clickjacking. X-Content-Type-Options prevents MIME
# sniffing. Referrer-Policy limits referrer leakage to external origins.
# =============================================================================

resource "aws_cloudfront_response_headers_policy" "security_headers" {
  name    = "${var.project_name}-${var.environment}-security-headers"
  comment = "Security response headers for CRM CloudFront distribution"

  security_headers_config {
    strict_transport_security {
      access_control_max_age_sec = 31536000
      include_subdomains         = true
      preload                    = true
      override                   = true
    }

    content_type_options {
      override = true
    }

    frame_options {
      frame_option = "SAMEORIGIN"
      override     = true
    }

    xss_protection {
      mode_block = true
      protection = true
      override   = true
    }

    referrer_policy {
      referrer_policy = "strict-origin-when-cross-origin"
      override        = true
    }
  }
}


resource "aws_cloudfront_distribution" "main" {
  enabled             = true
  is_ipv6_enabled     = true
  comment             = "${var.project_name}-${var.environment} CRM frontend + API distribution"
  default_root_object = "index.html"
  price_class         = var.cloudfront_price_class
  web_acl_id          = aws_wafv2_web_acl.cloudfront.arn

  # Custom domain aliases  -  empty when no domain configured (uses CloudFront default cert)
  aliases = var.domain_name != "" ? [var.domain_name, "www.${var.domain_name}"] : []

  # CKV_AWS_86: CloudFront access logging to the dedicated S3 bucket.
  # logging_config.bucket must be the bucket_domain_name (format: bucket.s3.amazonaws.com),
  # NOT the bucket ID  -  CloudFront rejects bucket IDs for the logging_config.bucket attribute.
  logging_config {
    include_cookies = false
    bucket          = aws_s3_bucket.cloudfront_logs.bucket_domain_name
    prefix          = "cloudfront/"
  }

  # --- Origin 1: S3 Frontend ---
  # OAC signs all requests; S3 bucket policy (below) validates the OAC ARN
  origin {
    origin_id                = "s3-frontend"
    domain_name              = var.s3_frontend_bucket_domain_name
    origin_access_control_id = aws_cloudfront_origin_access_control.frontend.id
  }

  # --- Origin 2: ALB API ---
  # Uses HTTPS origin when alb_origin_domain is set (api-origin.{domain_name} resolves
  # to ALB via Route53 alias; ALB ACM cert includes this SAN → TLS handshake succeeds).
  # Falls back to http-only on the raw ALB DNS name when no domain is configured.
  origin {
    origin_id   = "alb-api"
    domain_name = var.alb_origin_domain != "" ? var.alb_origin_domain : var.alb_dns_name

    custom_origin_config {
      http_port              = 80
      https_port             = 443
      origin_protocol_policy = var.alb_origin_domain != "" ? "https-only" : "http-only"
      origin_ssl_protocols   = ["TLSv1.2"]
    }
  }

  # --- Default Cache Behaviour: S3 Frontend ---
  # CachingOptimized (AWS managed) caches S3 responses with compression.
  # redirect-to-https ensures all HTTP traffic is upgraded at the edge.
  default_cache_behavior {
    target_origin_id       = "s3-frontend"
    viewer_protocol_policy = "redirect-to-https"
    allowed_methods        = ["GET", "HEAD", "OPTIONS"]
    cached_methods         = ["GET", "HEAD"]

    # CachingOptimized managed policy  -  optimised for static assets
    cache_policy_id = "658327ea-f89d-4fab-a63d-7e88639e58f6"

    compress = true # Gzip/Brotli compression at the edge for eligible content types

    response_headers_policy_id = aws_cloudfront_response_headers_policy.security_headers.id

    function_association {
      event_type   = "viewer-request"
      function_arn = aws_cloudfront_function.spa_router.arn
    }
  }

  # --- Ordered Cache Behaviour: ALB API (/api/*) ---
  # Priority 0 (first ordered_cache_behavior)  -  evaluated before the default.
  # CachingDisabled + AllViewerExceptHostHeader: no caching; forward all viewer
  # headers except Host (CloudFront's Host header would override the ALB's
  # routing rules, causing 400/503 errors).
  ordered_cache_behavior {
    path_pattern           = "/api/*"
    target_origin_id       = "alb-api"
    viewer_protocol_policy = "redirect-to-https"
    allowed_methods        = ["DELETE", "GET", "HEAD", "OPTIONS", "PATCH", "POST", "PUT"]
    cached_methods         = ["GET", "HEAD"]

    # CachingDisabled managed policy  -  all API responses bypass CloudFront cache
    cache_policy_id = "4135ea2d-6df8-44a3-9df3-4b5a84be39ad"

    # AllViewerExceptHostHeader  -  forwards all request headers/cookies/query strings
    # except Host; prevents CloudFront's synthetic Host from reaching the ALB
    origin_request_policy_id = "b689b0a8-53d0-40ab-baf2-68738e2966ac"

    compress = false # API responses are typically JSON; compression benefit is minimal

    response_headers_policy_id = aws_cloudfront_response_headers_policy.security_headers.id
  }

  # --- Viewer Certificate ---
  # Single block using null-conditional attributes:
  #   No domain: cloudfront_default_certificate = true (CloudFront *.cloudfront.net cert)
  #   With domain: acm_certificate_arn set; TLS 1.2+ minimum; SNI only (no dedicated IP)
  viewer_certificate {
    cloudfront_default_certificate = var.domain_name == "" ? true : null
    acm_certificate_arn            = var.domain_name != "" && var.acm_cert_cloudfront_arn != "" ? var.acm_cert_cloudfront_arn : null
    ssl_support_method             = var.domain_name != "" ? "sni-only" : null
    # TLSv1.2_2021 when a custom domain is configured (acm_certificate_arn is set, SNI-only).
    # When cloudfront_default_certificate = true (no domain), AWS enforces TLSv1 as the minimum
    # and rejects stricter values at the API level — this conditional is required, not optional.
    # Root variables.tf validation blocks prod deployments from using an empty domain_name.
    minimum_protocol_version = var.domain_name != "" ? "TLSv1.2_2021" : "TLSv1"
  }

  restrictions {
    geo_restriction {
      restriction_type = "none" # No geo-blocking  -  global bank serves international clients
    }
  }

  tags = {
    Name      = "${var.project_name}-${var.environment}-cloudfront"
    Component = "cloudfront"
  }
}


# =============================================================================
# S3 Frontend Bucket Policy  -  OAC Access Grant
#
# Grants the CloudFront distribution read access to the frontend S3 bucket via
# OAC. The condition key "AWS:SourceArn" (capital AWS) is required  -  lowercase
# "aws:SourceArn" silently fails to match the OAC condition and blocks all
# CloudFront access. Resource includes trailing /* to scope to objects only
# (bucket-level actions are not needed by CloudFront for serving content).
# =============================================================================

resource "aws_s3_bucket_policy" "frontend" {
  bucket = var.s3_frontend_bucket_id

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid    = "AllowCloudFrontOACRead"
        Effect = "Allow"
        Principal = {
          Service = "cloudfront.amazonaws.com"
        }
        Action   = "s3:GetObject"
        Resource = "${var.s3_frontend_bucket_arn}/*"
        Condition = {
          StringEquals = {
            # "AWS:SourceArn"  -  capital AWS required; lowercase silently mismatches OAC condition
            "AWS:SourceArn" = aws_cloudfront_distribution.main.arn
          }
        }
      },
      {
        Sid       = "DenyNonTLS"
        Effect    = "Deny"
        Principal = "*"
        Action    = "s3:*"
        Resource = [
          var.s3_frontend_bucket_arn,
          "${var.s3_frontend_bucket_arn}/*"
        ]
        Condition = {
          Bool = { "aws:SecureTransport" = "false" }
        }
      }
    ]
  })
}


# =============================================================================
# Route 53 Alias Records  -  Conditional on Custom Domain
#
# Created only when both domain_name and route53_zone_id are provided.
# Apex (bare domain) and www subdomain both point to the CloudFront distribution.
# CloudFront's hosted_zone_id (Z2FDTNDATAQYW2) is a fixed AWS constant.
# =============================================================================

resource "aws_route53_record" "apex" {
  count   = var.domain_name != "" && var.route53_zone_id != "" ? 1 : 0
  zone_id = var.route53_zone_id
  name    = var.domain_name
  type    = "A"

  alias {
    name                   = aws_cloudfront_distribution.main.domain_name
    zone_id                = aws_cloudfront_distribution.main.hosted_zone_id
    evaluate_target_health = false
  }
}

resource "aws_route53_record" "www" {
  count   = var.domain_name != "" && var.route53_zone_id != "" ? 1 : 0
  zone_id = var.route53_zone_id
  name    = "www.${var.domain_name}"
  type    = "A"

  alias {
    name                   = aws_cloudfront_distribution.main.domain_name
    zone_id                = aws_cloudfront_distribution.main.hosted_zone_id
    evaluate_target_health = false
  }
}
