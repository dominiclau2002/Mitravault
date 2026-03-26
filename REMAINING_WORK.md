# Remaining Work

## Feature 1 — User Management (user-service)

### Testing gaps
- [ ] ADMIN role flow — login as ADMIN, verify:
  - Can create AGENT but NOT ADMIN (role dropdown should not show Admin option)
  - Cannot change a user's role (role selector hidden in Edit modal)
  - Can disable / enable / reset password / delete users
- [ ] AGENT role flow — login as AGENT, verify:
  - Cannot access User Management page
  - Can only view their own profile
- [ ] Delete user happy path — disable a user, then delete, verify they disappear from the list
- [ ] Client reassignment end-to-end — disable an agent who has clients assigned, verify:
  - SQS event published to `client-agent-reassignment` queue
  - client-service redistributes the clients to active agents
  - Email notifications sent to affected clients and receiving agents (blocked on SES)

### Email / SES (blocked until SES is configured)
- [ ] Verify sender domain or email address in AWS SES console
- [ ] Test password reset email actually arrives in inbox
- [ ] Test client reassignment notification emails arrive (client + receiving agent)
- [ ] Connect email-service Docker stack to client-service LocalStack for local testing

### AWS Cognito groups (production)
- [ ] Create `ADMIN` group in real Cognito user pool (`ap-southeast-1_4LBje245x`)
- [ ] Create `AGENT` group in real Cognito user pool
- [ ] (ROOT_ADMIN group already exists and is set up)

### Production deployment
- [ ] Deploy user-service Lambda via Terraform (`infrastructure/terraform/`)
- [ ] Seed ROOT_ADMIN record in **production** DynamoDB table (not local Docker)
  - Use real Cognito sub: `194a55fc-8051-7035-e2e5-7cd4c9afedf9`
  - Email: `root@scrooge.bank`
- [ ] Deploy email-service Lambda via Terraform
- [ ] Verify production environment variables are set correctly in Lambda (Cognito pool, SES region, queue URLs)
- [ ] Verify production ALB routes traffic to user-service Lambda correctly

---

## Feature 2 — Client & Account Management

### Testing gaps
- [ ] Test client-service SOAP endpoints via frontend (list clients, assign agent, etc.)
- [ ] Test account_service SOAP endpoints via frontend
- [ ] Fix `GET /api/v1/clients` read-only transaction error (carried over — client-service GET endpoints)
- [ ] Test agent-client assignment flow end-to-end

### Infrastructure
- [ ] Create `account_service/.env` with real Cognito values for frontend integration
- [ ] Verify client-service JWT validation works with real Cognito tokens

---

## General / Cross-cutting

### CI/CD
- [ ] Review and test GitHub Actions pipeline
- [ ] Ensure environment variables only need to be changed in one place (`.env` / Terraform vars)
- [ ] Verify all services build and deploy cleanly from `main` branch

### GDPR
- [ ] Confirm DynamoDB TTL is enabled on the `users` table (2-year retention)
- [ ] Review GDPR requirements in `project_resources/gdpr_requirements.md` for any gaps
