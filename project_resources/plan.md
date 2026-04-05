# Security Remediation Implementation Plan

## Context

This plan addresses the open security gaps identified in `.claude/plan.md` for the Scrooge Global Bank CRM infrastructure (AWS/Terraform). The remediations are:

- **HP-01**: Add subnet-level NACL controls (currently no NACLs exist)
- **HP-02**: Switch CloudFront→ALB origin from `http-only` to `https-only`
- **HP-04**: Formally document risk acceptance for absent AWS Network Firewall / Shield Advanced
- **HP-05**: Prevent TLS 1.0 fallback in CloudFront when `domain_name` is unset

HP-03 (Cognito MFA) remains ON HOLD per the existing plan — not in scope here.

---

## Feasibility Assessment

**HP-01 (NACLs):** Fully feasible. No existing NACLs to migrate. All required subnet IDs and CIDR variables are already in scope inside the vpc-networking module. Pure addition — no existing resources changed.

**HP-02 (HTTPS origin):** Feasible with a two-phase apply. The root cause is an SSL mismatch: the ALB cert covers `crm.itsag1t2.com` but CloudFront connects using the raw ALB hostname (`itsa-testing-setup-dev-alb-*.elb.amazonaws.com`). The fix is to add `api-origin.{domain_name}` as a SAN to the ALB cert and create a Route53 A alias for it pointing to the ALB, then update CloudFront to use that hostname. Both dev (`crm.itsag1t2.com`) and prod (`crm.cs301g1t2.com`) already have `domain_name` set.

**HP-04 (Risk acceptance):** Documentation-only change.

**HP-05 (TLS baseline):** The `TLSv1` fallback in cdn/main.tf is an AWS API hard constraint when `cloudfront_default_certificate = true` — it cannot be removed. The fix is a variable validation block in `variables.tf` that blocks deployment to prod with an empty `domain_name`.

---

## Critical Files

| File | Changes |
|------|---------|
| `infrastructure/terraform/modules/vpc-networking/main.tf` | Add 3 NACL resources + 6 association resources |
| `infrastructure/terraform/main.tf` | Add `api-origin` SAN to ALB cert, expand `validation_domains` and DVO locals, add Route53 alias record, thread new variable into cdn module call |
| `infrastructure/terraform/modules/cdn/main.tf` | Update ALB origin block (protocol + domain), add comment to TLS fallback |
| `infrastructure/terraform/modules/cdn/variables.tf` | Add `alb_origin_domain` variable |
| `infrastructure/terraform/variables.tf` | Add prod validation to `domain_name` variable |
| `infrastructure/terraform/modules/security/main.tf` | Add HP-04 risk acceptance comment block |

---

## Implementation

### Phase 1 — HP-01: Subnet-Level NACLs

**File:** `infrastructure/terraform/modules/vpc-networking/main.tf` — append after the VPC endpoints section (after line 302).

Add 3 `aws_network_acl` resources and 6 `aws_network_acl_association` resources. All inline `ingress`/`egress` blocks; no separate `aws_network_acl_rule` resources needed.

#### NACL 1: Public tier (`aws_network_acl.public`)

Covers ALB + NAT Gateway subnets. Stateless — must allow both request and ephemeral return paths.

```hcl
# Public tier NACL — ALB (ports 80/443 from internet) + NAT Gateway egress.
# Stateless: inbound allows user→ALB and NAT return from internet;
# outbound allows ALB→ECS forwarding (8080) and return traffic to users/internet.
resource "aws_network_acl" "public" {
  vpc_id = aws_vpc.main.id

  # ── Inbound ────────────────────────────────────────────────────────
  ingress {
    rule_no    = 100
    protocol   = "tcp"
    from_port  = 443
    to_port    = 443
    cidr_block = "0.0.0.0/0"
    action     = "allow"
  }
  ingress {
    rule_no    = 110
    protocol   = "tcp"
    from_port  = 80
    to_port    = 80
    cidr_block = "0.0.0.0/0"
    action     = "allow"
  }
  # Ephemeral return from internet (NAT GW response traffic)
  ingress {
    rule_no    = 120
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = "0.0.0.0/0"
    action     = "allow"
  }
  # Ephemeral return from ECS tasks in private-app-1 to ALB
  ingress {
    rule_no    = 200
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = var.private_app_subnet_cidrs[0]
    action     = "allow"
  }
  # Ephemeral return from ECS tasks in private-app-2 to ALB
  ingress {
    rule_no    = 210
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = var.private_app_subnet_cidrs[1]
    action     = "allow"
  }
  ingress {
    rule_no    = 32000
    protocol   = "-1"
    from_port  = 0
    to_port    = 0
    cidr_block = "0.0.0.0/0"
    action     = "deny"
  }

  # ── Outbound ───────────────────────────────────────────────────────
  # HTTPS return to internet (CloudFront) + NAT GW outbound
  egress {
    rule_no    = 100
    protocol   = "tcp"
    from_port  = 443
    to_port    = 443
    cidr_block = "0.0.0.0/0"
    action     = "allow"
  }
  # HTTP return to internet (redirect responses)
  egress {
    rule_no    = 110
    protocol   = "tcp"
    from_port  = 80
    to_port    = 80
    cidr_block = "0.0.0.0/0"
    action     = "allow"
  }
  # Ephemeral return to internet (ALB→user response traffic)
  egress {
    rule_no    = 120
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = "0.0.0.0/0"
    action     = "allow"
  }
  # ALB forwards requests to ECS in private-app-1
  egress {
    rule_no    = 200
    protocol   = "tcp"
    from_port  = 8080
    to_port    = 8080
    cidr_block = var.private_app_subnet_cidrs[0]
    action     = "allow"
  }
  # ALB forwards requests to ECS in private-app-2
  egress {
    rule_no    = 210
    protocol   = "tcp"
    from_port  = 8080
    to_port    = 8080
    cidr_block = var.private_app_subnet_cidrs[1]
    action     = "allow"
  }
  # NAT GW returns responses to ECS in private-app-1 (ephemeral)
  egress {
    rule_no    = 300
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = var.private_app_subnet_cidrs[0]
    action     = "allow"
  }
  # NAT GW returns responses to ECS in private-app-2 (ephemeral)
  egress {
    rule_no    = 310
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = var.private_app_subnet_cidrs[1]
    action     = "allow"
  }
  egress {
    rule_no    = 32000
    protocol   = "-1"
    from_port  = 0
    to_port    = 0
    cidr_block = "0.0.0.0/0"
    action     = "deny"
  }

  tags = {
    Name = "${var.project_name}-${var.environment}-nacl-public"
  }
}
```

#### NACL 2: Private-App tier (`aws_network_acl.private_app`)

Covers ECS Fargate task subnets. Inbound: ALB (8080) + NAT return (ephemeral from internet) + DB responses (ephemeral from private-db). Outbound: NAT egress (443) + RDS (5432) + Redis (6379) + ephemeral return to ALB.

```hcl
# Private-app tier NACL — ECS Fargate tasks.
# Inbound: ALB→ECS (8080), NAT return (internet), DB responses.
# Outbound: NAT egress (443), RDS (5432), Redis (6379), ephemeral return to ALB.
resource "aws_network_acl" "private_app" {
  vpc_id = aws_vpc.main.id

  # ── Inbound ────────────────────────────────────────────────────────
  # ALB in public-1 forwards requests to ECS
  ingress {
    rule_no    = 100
    protocol   = "tcp"
    from_port  = 8080
    to_port    = 8080
    cidr_block = var.public_subnet_cidrs[0]
    action     = "allow"
  }
  # ALB in public-2 forwards requests to ECS
  ingress {
    rule_no    = 110
    protocol   = "tcp"
    from_port  = 8080
    to_port    = 8080
    cidr_block = var.public_subnet_cidrs[1]
    action     = "allow"
  }
  # NAT return traffic from internet (DynamoDB, SQS, Cognito, ECR, CloudWatch)
  ingress {
    rule_no    = 200
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = "0.0.0.0/0"
    action     = "allow"
  }
  # Ephemeral returns from RDS/ElastiCache in private-db-1
  ingress {
    rule_no    = 300
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = var.private_db_subnet_cidrs[0]
    action     = "allow"
  }
  # Ephemeral returns from RDS/ElastiCache in private-db-2
  ingress {
    rule_no    = 310
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = var.private_db_subnet_cidrs[1]
    action     = "allow"
  }
  ingress {
    rule_no    = 32000
    protocol   = "-1"
    from_port  = 0
    to_port    = 0
    cidr_block = "0.0.0.0/0"
    action     = "deny"
  }

  # ── Outbound ───────────────────────────────────────────────────────
  # NAT egress: DynamoDB, SQS, Cognito, CloudWatch, ECR public, VPC endpoints
  egress {
    rule_no    = 100
    protocol   = "tcp"
    from_port  = 443
    to_port    = 443
    cidr_block = "0.0.0.0/0"
    action     = "allow"
  }
  # RDS PostgreSQL in private-db-1
  egress {
    rule_no    = 200
    protocol   = "tcp"
    from_port  = 5432
    to_port    = 5432
    cidr_block = var.private_db_subnet_cidrs[0]
    action     = "allow"
  }
  # RDS PostgreSQL in private-db-2
  egress {
    rule_no    = 210
    protocol   = "tcp"
    from_port  = 5432
    to_port    = 5432
    cidr_block = var.private_db_subnet_cidrs[1]
    action     = "allow"
  }
  # ElastiCache Redis in private-db-1
  egress {
    rule_no    = 300
    protocol   = "tcp"
    from_port  = 6379
    to_port    = 6379
    cidr_block = var.private_db_subnet_cidrs[0]
    action     = "allow"
  }
  # ElastiCache Redis in private-db-2
  egress {
    rule_no    = 310
    protocol   = "tcp"
    from_port  = 6379
    to_port    = 6379
    cidr_block = var.private_db_subnet_cidrs[1]
    action     = "allow"
  }
  # Ephemeral return to ALB in public-1
  egress {
    rule_no    = 400
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = var.public_subnet_cidrs[0]
    action     = "allow"
  }
  # Ephemeral return to ALB in public-2
  egress {
    rule_no    = 410
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = var.public_subnet_cidrs[1]
    action     = "allow"
  }
  egress {
    rule_no    = 32000
    protocol   = "-1"
    from_port  = 0
    to_port    = 0
    cidr_block = "0.0.0.0/0"
    action     = "deny"
  }

  tags = {
    Name = "${var.project_name}-${var.environment}-nacl-private-app"
  }
}
```

#### NACL 3: Private-DB tier (`aws_network_acl.private_db`)

Covers RDS Aurora + ElastiCache Redis subnets. No internet path — fully isolated. Includes Aurora inter-node replication (writer in AZ-1a ↔ reader in AZ-1b, port 5432).

```hcl
# Private-db tier NACL — Aurora RDS + ElastiCache Redis.
# No internet path. Only traffic: ECS→RDS (5432), ECS→Redis (6379),
# Aurora intra-cluster replication (5432 between db subnets).
resource "aws_network_acl" "private_db" {
  vpc_id = aws_vpc.main.id

  # ── Inbound ────────────────────────────────────────────────────────
  ingress {
    rule_no    = 100
    protocol   = "tcp"
    from_port  = 5432
    to_port    = 5432
    cidr_block = var.private_app_subnet_cidrs[0]
    action     = "allow"
  }
  ingress {
    rule_no    = 110
    protocol   = "tcp"
    from_port  = 5432
    to_port    = 5432
    cidr_block = var.private_app_subnet_cidrs[1]
    action     = "allow"
  }
  # Aurora inter-node replication: db-1 ↔ db-2
  ingress {
    rule_no    = 120
    protocol   = "tcp"
    from_port  = 5432
    to_port    = 5432
    cidr_block = var.private_db_subnet_cidrs[0]
    action     = "allow"
  }
  ingress {
    rule_no    = 130
    protocol   = "tcp"
    from_port  = 5432
    to_port    = 5432
    cidr_block = var.private_db_subnet_cidrs[1]
    action     = "allow"
  }
  ingress {
    rule_no    = 200
    protocol   = "tcp"
    from_port  = 6379
    to_port    = 6379
    cidr_block = var.private_app_subnet_cidrs[0]
    action     = "allow"
  }
  ingress {
    rule_no    = 210
    protocol   = "tcp"
    from_port  = 6379
    to_port    = 6379
    cidr_block = var.private_app_subnet_cidrs[1]
    action     = "allow"
  }
  # Ephemeral returns for Aurora intra-cluster replication acks
  ingress {
    rule_no    = 300
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = var.private_db_subnet_cidrs[0]
    action     = "allow"
  }
  ingress {
    rule_no    = 310
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = var.private_db_subnet_cidrs[1]
    action     = "allow"
  }
  ingress {
    rule_no    = 32000
    protocol   = "-1"
    from_port  = 0
    to_port    = 0
    cidr_block = "0.0.0.0/0"
    action     = "deny"
  }

  # ── Outbound ───────────────────────────────────────────────────────
  # Ephemeral returns to ECS in private-app-1 (RDS/Redis responses)
  egress {
    rule_no    = 100
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = var.private_app_subnet_cidrs[0]
    action     = "allow"
  }
  # Ephemeral returns to ECS in private-app-2
  egress {
    rule_no    = 110
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = var.private_app_subnet_cidrs[1]
    action     = "allow"
  }
  # Aurora intra-cluster replication outbound db-1→db-2 and db-2→db-1
  egress {
    rule_no    = 200
    protocol   = "tcp"
    from_port  = 5432
    to_port    = 5432
    cidr_block = var.private_db_subnet_cidrs[0]
    action     = "allow"
  }
  egress {
    rule_no    = 210
    protocol   = "tcp"
    from_port  = 5432
    to_port    = 5432
    cidr_block = var.private_db_subnet_cidrs[1]
    action     = "allow"
  }
  # Ephemeral returns for Aurora replication acks outbound
  egress {
    rule_no    = 300
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = var.private_db_subnet_cidrs[0]
    action     = "allow"
  }
  egress {
    rule_no    = 310
    protocol   = "tcp"
    from_port  = 1024
    to_port    = 65535
    cidr_block = var.private_db_subnet_cidrs[1]
    action     = "allow"
  }
  egress {
    rule_no    = 32000
    protocol   = "-1"
    from_port  = 0
    to_port    = 0
    cidr_block = "0.0.0.0/0"
    action     = "deny"
  }

  tags = {
    Name = "${var.project_name}-${var.environment}-nacl-private-db"
  }
}
```

#### Subnet Associations

```hcl
resource "aws_network_acl_association" "public_1" {
  subnet_id      = aws_subnet.public_1.id
  network_acl_id = aws_network_acl.public.id
}
resource "aws_network_acl_association" "public_2" {
  subnet_id      = aws_subnet.public_2.id
  network_acl_id = aws_network_acl.public.id
}
resource "aws_network_acl_association" "private_app_1" {
  subnet_id      = aws_subnet.private_app_1.id
  network_acl_id = aws_network_acl.private_app.id
}
resource "aws_network_acl_association" "private_app_2" {
  subnet_id      = aws_subnet.private_app_2.id
  network_acl_id = aws_network_acl.private_app.id
}
resource "aws_network_acl_association" "private_db_1" {
  subnet_id      = aws_subnet.private_db_1.id
  network_acl_id = aws_network_acl.private_db.id
}
resource "aws_network_acl_association" "private_db_2" {
  subnet_id      = aws_subnet.private_db_2.id
  network_acl_id = aws_network_acl.private_db.id
}
```

> **Note on apply safety:** Terraform replaces the default AWS-managed NACL association atomically. During the transition (~1 second), the subnet briefly falls back to the VPC default NACL (allow-all). Security groups are active throughout and enforce traffic controls, so there is no real exposure window.

---

### Phase 2 — HP-02: CloudFront HTTPS Origin (two-step apply)

**Root cause:** CloudFront's origin is set to `var.alb_dns_name` (`cdn/main.tf:389`). With `origin_protocol_policy = "https-only"`, CloudFront validates TLS using the origin hostname as SNI. The ALB cert covers `crm.itsag1t2.com` — not the raw ALB DNS — causing validation failure. Fix: create `api-origin.{domain_name}` as a Route53 alias → ALB, add it to the ALB cert as a SAN, use it as the CloudFront origin hostname.

#### Step A — Extend ALB cert and create Route53 alias (apply separately first)

**File:** `infrastructure/terraform/main.tf`

**Change 1 — Add `api-origin` SAN to ALB cert (line 43):**

```hcl
# Before:
subject_alternative_names = ["www.${var.domain_name}"]

# After:
subject_alternative_names = ["www.${var.domain_name}", "api-origin.${var.domain_name}"]
```

**Change 2 — Expand `validation_domains` and add `alb_cert_dvo` local (lines 63-72):**

```hcl
locals {
  validation_domains = var.domain_name != "" ? toset([
    var.domain_name,
    "www.${var.domain_name}",
    "api-origin.${var.domain_name}",
  ]) : toset([])

  cloudfront_cert_dvo = var.domain_name != "" ? {
    for dvo in aws_acm_certificate.cloudfront[0].domain_validation_options :
    dvo.domain_name => dvo
  } : {}

  alb_cert_dvo = var.domain_name != "" ? {
    for dvo in aws_acm_certificate.alb[0].domain_validation_options :
    dvo.domain_name => dvo
  } : {}

  # Merged DVO map: CloudFront cert covers apex + www (same CNAME as ALB cert).
  # ALB cert additionally covers api-origin.* — its DVO entry provides the
  # validation record for that SAN. The merge uses ALB entries for duplicates,
  # which is safe because both certs produce the same CNAME value for shared domains.
  merged_cert_dvo = merge(local.cloudfront_cert_dvo, local.alb_cert_dvo)
}
```

**Change 3 — Update `aws_route53_record.acm_validation` to use `merged_cert_dvo` (lines 74-82):**

```hcl
resource "aws_route53_record" "acm_validation" {
  for_each        = local.validation_domains
  zone_id         = data.aws_route53_zone.main[0].zone_id
  name            = local.merged_cert_dvo[each.value].resource_record_name
  type            = local.merged_cert_dvo[each.value].resource_record_type
  ttl             = 60
  records         = [local.merged_cert_dvo[each.value].resource_record_value]
  allow_overwrite = true
}
```

**Change 4 — Add Route53 A alias record for `api-origin.{domain_name}` (insert after line 97):**

```hcl
# Route 53 alias for CloudFront→ALB HTTPS origin.
# api-origin.{domain_name} → ALB (not CloudFront), so CloudFront can use HTTPS
# with a cert that validates against this hostname. ALB cert includes this SAN.
resource "aws_route53_record" "alb_origin" {
  count   = var.domain_name != "" ? 1 : 0
  zone_id = data.aws_route53_zone.main[0].zone_id
  name    = "api-origin.${var.domain_name}"
  type    = "A"

  alias {
    name                   = module.compute.alb_dns_name
    zone_id                = module.compute.alb_zone_id
    evaluate_target_health = false
  }
}
```

Apply step A in isolation using targets:
```
terraform apply \
  -target=aws_acm_certificate.alb \
  -target=aws_route53_record.acm_validation \
  -target=aws_acm_certificate_validation.alb \
  -target=aws_route53_record.alb_origin
```
Wait for ACM to issue the new cert (typically 1-3 min after DNS CNAME propagates).

#### Step B — Switch CloudFront origin to HTTPS

**File:** `infrastructure/terraform/modules/cdn/variables.tf` — append:

```hcl
variable "alb_origin_domain" {
  description = "FQDN for the ALB CloudFront origin (e.g. api-origin.crm.example.com). When set, origin uses HTTPS-only with validated ACM cert. Falls back to alb_dns_name with http-only if empty."
  type        = string
  default     = ""
}
```

**File:** `infrastructure/terraform/modules/cdn/main.tf` — replace lines 384-401:

```hcl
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
```

**File:** `infrastructure/terraform/main.tf` — add one line to the `module "cdn"` block (after line 376):

```hcl
  alb_origin_domain = var.domain_name != "" ? "api-origin.${var.domain_name}" : ""
```

Apply the full plan after step A is confirmed.

---

### Phase 3 — HP-05: Enforce domain_name in prod

**File:** `infrastructure/terraform/variables.tf` — add validation block to the `domain_name` variable:

```hcl
  validation {
    condition     = var.environment != "prod" || var.domain_name != ""
    error_message = "domain_name must be set for prod. An empty domain_name in prod falls back to TLSv1 on CloudFront and disables HTTPS enforcement."
  }
```

**File:** `infrastructure/terraform/modules/cdn/main.tf` line 453 — replace comment only (no logic change):

```hcl
  # TLSv1.2_2021 when a custom domain is configured (acm_certificate_arn is set, SNI-only).
  # When cloudfront_default_certificate = true (no domain), AWS enforces TLSv1 as the minimum
  # and rejects stricter values at the API level — this conditional is required, not optional.
  # Root variables.tf validation blocks prod deployments from using an empty domain_name.
  minimum_protocol_version = var.domain_name != "" ? "TLSv1.2_2021" : "TLSv1"
```

---

### Phase 4 — HP-04: Formal Risk Acceptance

**File:** `infrastructure/terraform/modules/security/main.tf` — insert before the existing WAF Web ACL resource (currently around line 160):

```hcl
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
```

---

## Verification Steps

After applying all phases, validate:

1. **NACLs applied:** `terraform state list | grep aws_network_acl` should show 9 resources (3 NACLs + 6 associations). Confirm each subnet's NACL association in the AWS Console (VPC → Subnets → Network ACL tab).

2. **No routing breakage:** Hit the application end-to-end — CloudFront → ALB → ECS → RDS response should return 200. Test the `/api/*` path and the SPA frontend.

3. **HTTPS origin validated:** CloudFront origin should show `https-only` in the AWS Console. Confirm the ALB cert now lists `api-origin.{domain_name}` as a SAN in ACM.

4. **TLSv1 validation:** Run `terraform validate` — it should succeed. Attempt `terraform plan` with `domain_name = ""` and `environment = "prod"` in a tfvars — it should fail with the validation error message.

5. **Direct ALB bypass attempt:** Attempt to reach `https://{alb_dns_name}` directly. Should receive a 404 fixed response (ALB default action) — not a valid API response — confirming WAF is not bypassed but also confirming HTTPS listener is live.

6. `terraform fmt -check -recursive` — should pass with no diffs.
7. `terraform validate` — should pass.
