# Security Audit Findings

Date: 2026-04-03  
Repository: CS301 Scrooge Global Bank  
Scope: Entire repository except `cognito-simulator` (excluded by request)

## Assessment Basis

- Static code and Terraform review.
- Architecture/data-flow derived primarily from `infrastructure/terraform`.
- Focus areas aligned to requested controls:
- GDPR (including Article 17 erasure capability)
- PCI-DSS-aligned access control, authentication, and logging hygiene
- PII protection in logs and data handling

## Architecture and Data Flow (Derived)

1. Edge and ingress

- Users access the SPA via CloudFront.
- CloudFront forwards API traffic to ALB.
- ALB routes `/api/v1/clients*` and `/api/v1/accounts*` to ECS services, and `/api/v1/users*`, `/api/v1/transactions*`, `/api/v1/fraud*`, `/api/v1/logs*` to Lambda targets.

2. Identity and authentication

- Cognito is the IdP for user authentication/JWT issuance.
- Most services validate Cognito JWTs; notable exceptions are listed in findings.

3. Service and data plane

- `client` service (ECS) uses Aurora PostgreSQL + Redis.
- `account_service` (ECS) uses DynamoDB + Redis.
- `transaction_query` and `audit_query` use Lambda + DynamoDB.
- `user-service` Lambda manages users and Cognito admin operations.

4. Eventing and audit pipeline

- Application events are sent to SQS logging queue.
- `logging-lambda` consumes queue records and writes audit logs to DynamoDB Logs table.
- GDPR erasure flow is orchestrated in `client` service and calls downstream services + DynamoDB log deletion.

## Findings (Severity Ordered)

## Critical

### F-001: Unauthenticated transaction and fraud query endpoints exposed via ALB

- Severity: **Critical**
- OWASP vulnerability mapping:
  - API2:2023 Broken Authentication
  - API5:2023 Broken Function Level Authorization
  - API6:2023 Unrestricted Access to Sensitive Business Flows
- Affected evidence:
  - `transaction/src/main/java/com/scrooge/transaction/lambda/TransactionQueryHandler.java:74`
  - `transaction/src/main/java/com/scrooge/transaction/lambda/TransactionQueryHandler.java:78`
  - `transaction/src/main/java/com/scrooge/transaction/lambda/TransactionQueryHandler.java:82`
  - `transaction/src/main/java/com/scrooge/transaction/lambda/TransactionQueryHandler.java:86`
  - `transaction/src/main/java/com/scrooge/transaction/lambda/TransactionQueryHandler.java:94`
  - `infrastructure/terraform/modules/compute/main.tf:774`
  - `infrastructure/terraform/modules/compute/main.tf:801`
- Description:
  - Only `/api/v1/transactions/agent` checks for bearer token/role.
  - `/api/v1/transactions?clientId=...`, `/api/v1/transactions/{id}`, `/api/v1/transactions/global-view`, and `/api/v1/fraud/pending` are reachable without authentication checks in handler routing.
  - ALB listener rules expose `/api/v1/transactions*` and `/api/v1/fraud*` to this Lambda.
  - Security impact:
  - Unauthorized data disclosure of transaction/fraud information.
  - Compliance impact:
  - GDPR Article 5(1)(f), Article 32 (confidentiality/security of personal data).
  - PCI-DSS access-control intent (least privilege/need-to-know).
- Recommended remediation:
  1. Require verified JWT for all `/api/v1/transactions*` and `/api/v1/fraud*` routes.
  2. Enforce role + ownership checks per endpoint (ROOT_ADMIN/ADMIN/AGENT scoping).
  3. Add negative tests to assert anonymous requests are rejected (401/403).

### F-002: JWT claims are decoded without signature verification in transaction query Lambda

- Severity: **Critical**
- OWASP vulnerability mapping:
  - API2:2023 Broken Authentication
  - API8:2023 Security Misconfiguration
- Affected evidence:
  - `transaction/src/main/java/com/scrooge/transaction/lambda/TransactionQueryHandler.java:153`
  - `transaction/src/main/java/com/scrooge/transaction/lambda/TransactionQueryHandler.java:385`
- Description:
  - `decodeJwtPayload` Base64-decodes token payload and trusts claims without cryptographic verification of signature, issuer, expiration, or audience/client_id.
  - Security impact:
  - Token forgery/claim tampering can bypass role checks and authorization logic.
  - Compliance impact:
  - GDPR Article 32 (security of processing).
  - PCI-DSS authentication assurance intent.
- Recommended remediation:
  1. Replace custom decode with proper Cognito JWKS-based validation.
  2. Enforce `iss`, `exp`, `token_use`, and `client_id` checks.
  3. Centralize token validation utility and remove raw payload parsing.

## High

### (DONE) F-003: Account service lacks object-level authorization controls

- Severity: **High**
- OWASP vulnerability mapping:
  - API1:2023 Broken Object Level Authorization
  - API5:2023 Broken Function Level Authorization
- Affected evidence:
  - `account_service/src/main/java/com/example/account/config/HttpSecurityConfig.java:56`
  - `account_service/src/main/java/com/example/account/controller/AccountController.java:48`
  - `account_service/src/main/java/com/example/account/controller/AccountController.java:53`
  - `account_service/src/main/java/com/example/account/controller/AccountController.java:58`
  - `account_service/src/main/java/com/example/account/service/AccountService.java:36`
  - `account_service/src/main/java/com/example/account/service/AccountService.java:40`
  - `account_service/src/main/java/com/example/account/service/AccountService.java:50`
- Description:
  - HTTP security only enforces authenticated users, not per-role/per-owner authorization.
  - Endpoints allow listing all accounts and deleting all accounts by client ID with no explicit ownership/role checks in controller/service.
  - Security impact:
  - Horizontal privilege escalation and unauthorized account data operations.
  - Compliance impact:
  - GDPR confidentiality principle and access control expectations.
- Recommended remediation:
  1. Enforce role checks (ADMIN/AGENT boundaries) and ownership validation.
  2. Require explicit policy checks in service layer for every read/delete path.
  3. Add authorization unit/integration tests for cross-tenant/cross-agent access attempts.

### (DONE) F-004: GDPR deletion flow can leave partial data while deleting primary client record

- Severity: **High**
- OWASP vulnerability mapping:
  - API8:2023 Security Misconfiguration
  - API6:2023 Unrestricted Access to Sensitive Business Flows
- Affected evidence:
  - `client/src/main/java/com/scrooge/clientservice/service/ClientApplicationService.java:250`
  - `client/src/main/java/com/scrooge/clientservice/service/ClientApplicationService.java:252`
  - `client/src/main/java/com/scrooge/clientservice/service/ClientApplicationService.java:269`
  - `client/src/main/java/com/scrooge/clientservice/service/ClientApplicationService.java:270`
- Description:
  - Downstream cascade errors are caught and logged, but local client record is still deleted.
  - This can produce inconsistent erase state across systems.
  - Security/compliance impact:
  - GDPR Article 17 erasure requests may complete partially without guaranteed full deletion.
- Recommended remediation:
  1. Treat downstream delete failures as transaction failure (do not delete local client row).
  2. Implement compensating workflow/state machine with retry and completion status.
  3. Persist erasure job status and expose auditable completion evidence.

### (PARTIALLY DONE) F-005: GDPR log deletion path hardened, but prod URL wiring risk remains

- Severity: **High**
- OWASP vulnerability mapping:
  - API8:2023 Security Misconfiguration
  - API9:2023 Improper Inventory Management
- Affected evidence:
  - `client/src/main/resources/application.yml:107`
  - `client/src/main/resources/application.yml:108`
  - `client/src/main/resources/application.yml:109`
  - `client/src/main/java/com/scrooge/clientservice/service/GdprService.java:92`
  - `client/src/main/java/com/scrooge/clientservice/service/GdprService.java:94`
  - `client/src/main/java/com/scrooge/clientservice/service/GdprService.java:97`
  - `audit-query-lambda/handler.py:403`
  - `audit-query-lambda/handler.py:411`
  - `audit-query-lambda/handler.py:417`
  - `audit-query-lambda/tests/test_handler.py:33`
  - `infrastructure/terraform/modules/compute/main.tf:1055`
  - `infrastructure/terraform/modules/compute/main.tf:1074`
- Description:
  - `client-service` no longer deletes logs directly from DynamoDB; it delegates to `audit-query` via `AUDIT_SERVICE_URL`.
  - `audit-query` delete now paginates using `LastEvaluatedKey` and has test coverage for multi-page deletes.
  - Remaining risk: ECS client task definition does not inject `ACCOUNT_SERVICE_URL`, `TRANSACTION_SERVICE_URL`, and `AUDIT_SERVICE_URL`; `application.yml` falls back to localhost defaults.
  - This can cause GDPR erasure jobs to fail/retry/dead-letter in production if those env vars are omitted or misconfigured.
  - Compliance impact:
  - Risk of delayed or failed GDPR Article 17 erasure completion due to downstream endpoint misconfiguration.
- Recommended remediation:
  1. Inject required GDPR endpoint env vars in ECS client task definition (`ACCOUNT_SERVICE_URL`, `TRANSACTION_SERVICE_URL`, `AUDIT_SERVICE_URL`).
  2. Remove localhost defaults for these URLs in production profiles (or gate defaults to non-prod only).
  3. Add startup validation in `client-service` to fail fast when GDPR service URLs are missing/invalid for prod.
  4. Keep pagination and its tests in `audit-query` as mandatory controls.

### (DONE) F-006: PII is logged in plaintext in multiple services

- Severity: **High**
- OWASP vulnerability mapping:
  - API3:2023 Broken Object Property Level Authorization
  - API8:2023 Security Misconfiguration
- Affected evidence:
  - `client/src/main/java/com/scrooge/clientservice/service/ClientApplicationService.java:137`
  - `client/src/main/java/com/scrooge/clientservice/service/ClientApplicationService.java:342`
  - `client/src/main/java/com/scrooge/clientservice/service/ClientApplicationService.java:371`
  - `client/src/main/java/com/scrooge/clientservice/service/ClientApplicationService.java:381`
  - `client/src/main/java/com/scrooge/clientservice/service/ClientApplicationService.java:409`
  - `user-service/src/business/user_service.py:149`
  - `user-service/src/business/user_service.py:226`
  - `logging-lambda/handler.py:87`
  - `email-service/src/handler.py:31`
- Description:
  - Validation and operational logs include raw personal fields (email, phone, address, DOB, postal code).
  - Audit payload changes can carry PII (`email`) and are persisted as-is.
  - Email handler logs full failed message body.
  - Compliance impact:
  - GDPR data minimization/confidentiality concerns.
  - PCI-DSS logging/data-exposure principles (especially if cardholder-adjacent data appears).
- Recommended remediation:
  1. Introduce centralized log redaction/masking policy for PII fields.
  2. Remove raw values from validation logs; log field names/reasons only.
  3. Sanitize audit `changes` payload before persistence.
  4. Never log raw SQS/email payload bodies containing personal content.

### (DONE) F-007: User-service role authorization allows ADMIN to mutate non-AGENT users

- Severity: **High**
- OWASP vulnerability mapping:
  - API5:2023 Broken Function Level Authorization
  - API1:2023 Broken Object Level Authorization
- Affected evidence:
  - `user-service/src/business/user_service.py:344`
  - `user-service/src/business/user_service.py:388`
  - `user-service/src/business/user_service.py:410`
  - `user-service/src/business/user_service.py:426`
  - `user-service/src/business/user_service.py:441`
- Description:
  - Mutating operations (`update/disable/enable/delete/reset`) allow ADMIN and ROOT_ADMIN broadly.
  - Only ROOT_ADMIN target is blocked; ADMIN-to-ADMIN operations are not explicitly blocked.
  - Security impact:
  - Elevated privilege misuse and admin governance boundary violation.
- Recommended remediation:
  1. Enforce explicit target-role matrix for each operation.
  2. Restrict ADMIN mutations to AGENT users they own/manage.
  3. Add authorization tests for ADMIN -> ADMIN and cross-admin target cases.

## Medium

### F-008: Cognito MFA disabled in Terraform

- Severity: **Medium**
- OWASP vulnerability mapping:
  - API8:2023 Security Misconfiguration
  - API2:2023 Broken Authentication
- Affected evidence:
  - `infrastructure/terraform/modules/auth/main.tf:25`
- Description:
  - `mfa_configuration = "OFF"` and MFA blocks are commented out.
  - Compliance impact:
  - Weakens IAM hardening posture for privileged users.
- Recommended remediation:
  1. Enable MFA (`ON`) for production user pool.
  2. Enforce TOTP and/or email MFA based on policy and rollout plan.

### F-009: Frontend stores bearer token in localStorage

- Severity: **Medium**
- OWASP vulnerability mapping:
  - API8:2023 Security Misconfiguration
  - API2:2023 Broken Authentication
- Affected evidence:
  - `frontend/src/context/AuthContext.jsx:51`
  - `frontend/src/context/AuthContext.jsx:87`
  - `frontend/src/context/AuthContext.jsx:105`
  - `frontend/src/services/apiClient.js:6`
- Description:
  - Access token persistence in localStorage increases token theft risk if XSS occurs.
- Recommended remediation:
  1. Move tokens to secure httpOnly cookies where feasible.
  2. Tighten CSP and XSS defenses if localStorage approach is retained short-term.

### (NOT DOING, region restricted) F-010: WAF logging disabled due org SCP constraint

- Severity: **Medium**
- OWASP vulnerability mapping:
  - API8:2023 Security Misconfiguration
- Affected evidence:
  - `infrastructure/terraform/modules/cdn/main.tf:325`
- Description:
  - WAF WebACL is active but logging resources are removed due SCP deny on us-east-1 log-group creation.
  - Security impact:
  - Reduced forensic visibility and incident investigation capability.
- Recommended remediation:
  1. Request SCP exception for required WAF log resources.
  2. Re-enable WAF logging once exception exists.

### (DONE) F-011: S3 bucket policies do not explicitly enforce TLS-only transport

- Severity: **Medium**
- OWASP vulnerability mapping:
  - API8:2023 Security Misconfiguration
- Affected evidence:
  - `infrastructure/terraform/modules/storage/main.tf:257`
  - `infrastructure/terraform/modules/cdn/main.tf:513`
  - `infrastructure/terraform/modules/monitoring/main.tf:101`
- Description:
  - Current bucket policies focus on service principals and write/read grants.
  - No explicit `Deny` for requests with `aws:SecureTransport = false`.
- Recommended remediation:
  1. Add explicit TLS-only deny statements to all S3 bucket policies.
  2. Validate with policy-as-code checks (Checkov/OPA) in CI.

### F-012: API4 hardening gaps in resource consumption controls (unbounded reads and expensive scans)

- Severity: **Medium**
- OWASP vulnerability mapping:
  - API4:2023 Unrestricted Resource Consumption
  - API8:2023 Security Misconfiguration
- Affected evidence:
  - `account_service/src/main/java/com/example/account/repository/AccountRepository.java:293`
  - `account_service/src/main/java/com/example/account/repository/AccountRepository.java:300`
  - `client/src/main/java/com/scrooge/clientservice/service/ClientApplicationService.java:113`
  - `client/src/main/java/com/scrooge/clientservice/repository/ClientRepository.java:14`
  - `user-service/src/main.py:104`
  - `user-service/src/repository/user_repo.py:78`
  - `transaction/src/main/java/com/scrooge/transaction/lambda/TransactionQueryHandler.java:112`
  - `transaction/src/main/java/com/scrooge/transaction/lambda/TransactionQueryHandler.java:286`
  - `transaction/src/main/java/com/scrooge/transaction/repository/TransactionRepository.java:123`
  - `transaction/src/main/java/com/scrooge/transaction/repository/TransactionRepository.java:160`
  - `audit-query-lambda/handler.py:317`
  - `audit-query-lambda/handler.py:402`
  - `client/src/main/java/com/scrooge/clientservice/config/RestTemplateConfig.java:12`
- Description:
  - Multiple read paths return full datasets without pagination, including account listing, admin client listing, and user listing.
  - Transaction query paths still fetch full per-client datasets before applying downstream shaping/limits.
  - Full-table scans exist in transaction and audit query paths (including admin fallback scan path).
  - `RestTemplate` is created without explicit connect/read timeouts, increasing risk of hung downstream calls consuming worker threads.
  - Security impact:
  - Higher susceptibility to availability degradation and cost amplification under heavy or abusive request patterns.
- Recommended remediation:
  1. Add mandatory pagination (`page`, `size`) with conservative defaults and hard maximum caps for all list endpoints.
  2. Replace scan-based endpoints/fallbacks with indexed queries where possible; disable scan fallback in production by default.
  3. Push limits into repository/query layer (not only controller/lambda response shaping).
  4. Add per-principal and per-endpoint rate limiting and quotas at edge/app layers.
  5. Configure explicit connection/read timeouts for `RestTemplate` and standardize timeout budgets service-wide.
  6. Add resource-consumption tests (large tenant data, burst traffic, expensive filter combinations) to CI/perf pipelines.

### F-013: API7 hardening gaps in outbound URL validation and egress controls

- Severity: **Medium**
- OWASP vulnerability mapping:
  - API7:2023 Server Side Request Forgery
  - API8:2023 Security Misconfiguration
- Affected evidence:
  - `transaction/src/main/java/com/scrooge/transaction/service/AgentClientLookupService.java:28`
  - `transaction/src/main/java/com/scrooge/transaction/service/AgentClientLookupService.java:53`
  - `transaction/src/main/java/com/scrooge/transaction/lambda/TransactionQueryHandler.java:52`
  - `transaction/src/main/java/com/scrooge/transaction/lambda/TransactionQueryHandler.java:414`
  - `client/src/main/java/com/scrooge/clientservice/service/GdprService.java:62`
  - `client/src/main/java/com/scrooge/clientservice/service/GdprService.java:80`
  - `client/src/main/java/com/scrooge/clientservice/service/GdprService.java:156`
  - `audit-query-lambda/handler.py:153`
  - `audit-query-lambda/handler.py:157`
  - `audit-query-lambda/handler.py:198`
  - `metrics-checker-lambda/handler.py:54`
  - `metrics-checker-lambda/handler.py:121`
- Description:
  - Multiple server-side HTTP calls use environment/event-derived URLs without centralized allowlist validation.
  - URL construction is spread across services/lambdas, increasing drift risk and inconsistent safeguards.
  - Metrics checker accepts endpoint URLs from invocation event, which expands SSRF risk if invoke permissions are broad.
  - Security impact:
  - Misconfiguration or malicious URL injection into config/event inputs could trigger internal network access attempts from trusted compute.
- Recommended remediation:
  1. Introduce a shared outbound HTTP guard library enforcing strict hostname allowlists and `https`-only scheme.
  2. Block loopback/link-local/private address targets after DNS resolution; re-check on redirects.
  3. Restrict/disable runtime endpoint override via event payload for production Lambda paths.
  4. Add explicit URL validation (scheme/host/port/path constraints) before every outbound call.
  5. Enforce network egress constraints in AWS (security group/NACL/proxy pattern) so code-level misses are contained.
  6. Add SSRF-focused unit tests with malicious URL fixtures (metadata IPs, mixed-encoding hosts, redirect chains).

## Additional Observation (Non-deployed Code Path)

- `transaction/src/main/java/com/scrooge/transaction/config/HttpSecurityConfig.java:26` sets `.anyRequest().permitAll()`.
- Current Terraform routes transaction APIs to Lambda, not this Spring service, so this appears non-deployed today.
- If this service is ever exposed, this configuration would be a severe auth gap and must be fixed before deployment.

## Positive Controls Observed

- Broad encryption-at-rest coverage for RDS, DynamoDB, Redis, S3, and CloudWatch logs via KMS/AES256.
- CloudFront OAC configured for frontend bucket access path.
- ALB security-group design documents CloudFront-only ingress intent.

## Prioritized Remediation Plan

1. P0 (immediate)

- Fix transaction-query endpoint authentication and JWT verification (F-001, F-002).
- Stop plaintext PII logging (F-006).

2. P1 (next sprint)

- Fix account/user authorization boundaries (F-003, F-007).
- Make GDPR erasure atomic/retriable and complete (F-004, F-005).

3. P2 (hardening)

- Enable Cognito MFA (F-008).
- Re-enable WAF logging (F-010).
- Enforce TLS-only S3 bucket policies (F-011).
- Reduce token exposure in frontend storage model (F-009).
- Add API4 resource-governance controls (F-012).
- Add outbound URL allowlist/egress SSRF guardrails (F-013).

## Assumptions and Evidence Gaps

- This assessment is static and code-based; no runtime penetration test was executed.
- PCI-DSS attestation requires confirming whether cardholder data (PAN/CVV) is processed anywhere not visible in this codebase.
- Production AWS account controls (SCP, CloudTrail integrity controls, key policies) should be validated directly in account configuration during a live review.
