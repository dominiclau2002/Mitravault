# Security Gap Remediation Plan

Identified gaps from threat/vulnerability assessment against the Terraform infrastructure. Each entry documents the fix, breaking change risk, and cost impact.

---

## Gap 2 — ALB/CloudFront: No Secure Response Headers

**Asset**: `modules/cdn/main.tf`

**Gap**: No `aws_cloudfront_response_headers_policy` exists. Security headers (HSTS, X-Frame-Options, X-Content-Type-Options, XSS protection, Referrer-Policy) are not set on any response.

Note: The HTTPS listener on the ALB (`compute/main.tf:389`) is already coded correctly with `ELBSecurityPolicy-TLS13-1-2-2021-06` — it is conditional on `var.domain_name != ""`. This is a deployment configuration gap (no domain configured yet), not a Terraform code gap.

**Fix**:
1. Add `aws_cloudfront_response_headers_policy` resource to `modules/cdn/main.tf` with:
   - `strict_transport_security` (max-age 31536000, include subdomains)
   - `content_type_options` (nosniff)
   - `frame_options` (SAMEORIGIN)
   - `xss_protection` (mode block)
   - `referrer_policy` (strict-origin-when-cross-origin)
2. Attach `response_headers_policy_id` to both the `default_cache_behavior` (S3 frontend, line 439) and the `/api/*` `ordered_cache_behavior` (ALB origin, line 461) in `aws_cloudfront_distribution.main`.

**Breaking change**: CloudFront distribution update takes 2–5 minutes to propagate globally via rolling edge deployment. No downtime. **Zero service interruption risk.**

**Cost**: CloudFront response headers policies are **free**. No cost impact.

---

## Gap 3 — IAM: No Access Analyzer

**Asset**: `modules/security/main.tf`

**Gap**: No `aws_accessanalyzer_analyzer` resource provisioned. IAM Access Analyzer continuously monitors resource policies for unintended external access exposure (S3 buckets, IAM roles, KMS keys, Lambda functions).

**Fix**:
Add after the GitHub Actions role block (after line 2425):
```hcl
resource "aws_accessanalyzer_analyzer" "main" {
  analyzer_name = "${var.project_name}-${var.environment}-access-analyzer"
  type          = "ACCOUNT"
}
```
Optionally export the analyzer ARN via `modules/security/outputs.tf`.

**Breaking change**: Purely additive. New resource passively analyzes existing policies. No impact on any existing resource. **Zero risk.**

**Cost**: Account-level external access analysis is **free**. Unused access analysis (detects stale/over-permissive roles) costs $0.20/IAM role/month — this is a separate opt-in feature, not included here.

**Direction** Implement EXTERAL ACCESS ANALYSIS only. Do NOT implement internal or unused access analysis
---

## Gap 4 — Lambda: No KMS Encryption for Environment Variables

**Asset**: `modules/serverless/main.tf`, `modules/security/main.tf`

**Gap**: None of the 10 Lambda functions have `kms_key_arn` set. Environment variables are stored unencrypted at rest (beyond default AWS-managed encryption). Highest-risk functions are `sftp_fetch` and `s3_ingest`, which have SFTP credentials (host, port, username, password) as plaintext env vars.

**Fix**:
1. Add `aws_kms_key.lambda` + alias to `modules/security/main.tf`, following the same pattern as existing KMS keys (reference lines 863–906 for ElastiCache key as template).
2. Export `kms_lambda_arn` from `modules/security/outputs.tf`.
3. Add `kms_lambda_arn` variable to `modules/serverless/variables.tf`.
4. Wire the ARN through the serverless module call in root `main.tf`.
5. Add `kms_key_arn = var.kms_lambda_arn` to all 10 `aws_lambda_function` resources.
6. Add `kms:Decrypt` and `kms:GenerateDataKey` permissions on the new key to all Lambda execution roles in `modules/security/main.tf`.

**Breaking change**: Adding `kms_key_arn` to an existing Lambda triggers an in-place function configuration update — no cold start, no invocation interruption. KMS IAM permissions must be applied in the same `terraform apply` as the Lambda update to avoid a brief `AccessDeniedException` window. **Low risk if applied atomically.**

**Cost**: 1 KMS CMK = **$1/month**. KMS API calls ~**$0.03 per 10,000 requests** (negligible). Total: **~$1/month**.

---

## Gap 5 — EventBridge: No Schema Validation + No Bus Resource Policy

**Asset**: `modules/serverless/main.tf`

**Gap A**: No `aws_schemas_registry` or `aws_schemas_schema` resources exist. The event pattern filter on `aws_cloudwatch_event_rule.transaction_review` (line 802) only matches on `source` and `detail-type` — it does not validate the event payload structure.

**Gap B**: No `aws_cloudwatch_event_bus_policy` restricts who can call `events:PutEvents` on the default bus. Publishers are controlled only by IAM role policies (which are correctly scoped), but there is no bus-level deny for unexpected principals.

**Fix A — Schema Registry**:
- Add `aws_schemas_registry` resource to `modules/serverless/main.tf`.
- Add `aws_schemas_schema` for the `transaction-for-review` event with a JSON Schema definition matching the expected `detail` payload fields (transactionId, amount, clientId, agentId, timestamp).
- **Caveat**: AWS EventBridge does not natively reject non-conforming events at the bus. Schema registry provides documentation, SDK code generation, and discovery — not enforcement. Runtime payload validation must be enforced in the Lambda handler code.

**CRITICAL** 
- DO NOT APPLY FIX B FIRST. I do not want it to break anything
**Fix B — Bus Resource Policy**:
- Add `aws_cloudwatch_event_bus_policy` restricting `events:PutEvents` on the default bus to only the Lambda execution roles that publish events (`sftp_fetch`, `s3_ingest`, `anomaly_detection`).
- This requires passing those role ARNs as variables into the serverless module (currently they live in the security module outputs).

**Breaking change**:
- Schema registry: purely additive. **Zero risk.**
- Bus resource policy: **Moderate risk** — an incomplete publisher list will silently deny legitimate `PutEvents` calls and break the fraud detection pipeline. Audit all `events:PutEvents` callers before applying.

**Cost**: Manual schema creation is **free**. EventBridge Schema Discovery (auto-discovery) costs $0.10/million events — not required here. Bus resource policy is free. **$0/month**.

---

## Gap 6 — Secrets Manager: No Automatic Rotation

**Asset**: `modules/data-layer/main.tf`

**Gap**: Three secrets exist with no `aws_secretsmanager_secret_rotation` configured:
- `rds_master_password` (line 33)
- `redis_account_auth` (line 545)
- `redis_client_auth` (line 566)

**Fix — RDS password only (Redis deferred)**:
- Deploy the AWS-managed single-user rotation Lambda for Aurora PostgreSQL via the Serverless Application Repository (`aws_serverlessapplicationrepository_cloudformation_stack`).
- Add `aws_secretsmanager_secret_rotation` referencing the rotation Lambda ARN with `rotation_rules { automatically_after_days = 30 }`.
- The rotation Lambda requires VPC placement with access to the Aurora cluster SG.

**Redis rotation — deferred**: ElastiCache token rotation requires a `MODIFY` cluster operation to accept the new auth token before the old one is invalidated. Requires a custom rotation Lambda. High risk of service disruption if done incorrectly — defer to a dedicated task.

**Breaking change**:
- On the first rotation trigger, the RDS master password is reset and the secret value updated. ECS tasks that inject the secret at startup will use stale credentials until the next task restart. **Coordinate an ECS service redeploy immediately after first rotation.**
- In-flight DB connections using the old password will fail unless the application reconnects. **Moderate risk — requires change window.**

**Cost**: The AWS SAR rotation Lambda is free. Secrets Manager rotation API calls: **$0.05 per 10,000 API calls** (negligible). **~$0/month** additional cost.

---


## Summary

| # | Gap | Files to Change | Breaking Risk | Extra Cost |
|---|-----|----------------|---------------|------------|
| 2 | CloudFront secure headers | `modules/cdn/main.tf` | Zero | Free |
| 3 | IAM Access Analyzer | `modules/security/main.tf` | Zero | Free |
| 4 | Lambda env var KMS | `modules/security/main.tf`, `modules/serverless/main.tf`, root `main.tf` | Low (atomic apply) | ~$1/month |
| 5A | EventBridge schema registry | `modules/serverless/main.tf` | Zero | Free |
| 5B | EventBridge bus resource policy | `modules/serverless/main.tf` | Moderate (audit publishers) | Free |
| 6 | Secrets Manager rotation (RDS) | `modules/data-layer/main.tf` | Moderate (ECS restart needed) | Free |

## Recommended Implementation Order

1. Gap 3 — IAM Access Analyzer (zero risk, immediate value)
2. Gap 2 — CloudFront secure headers (zero risk, zero cost)
4. Gap 4 — Lambda KMS (apply atomically with IAM changes)
5. Gap 5A — EventBridge schema registry (zero risk)
6. Gap 5B — EventBridge bus resource policy (audit callers first)
7. Gap 6 — Secrets Manager rotation for RDS (schedule change window)

