# Terraform Deployment Task

## Context

CS301 CRM system for a bank. Multi-microservice architecture on AWS.
- **user-service** — Python 3.12 FastAPI Lambda (REST). Manages CRM staff (agents/admins).
- **email-service** — Python 3.12 Lambda. Consumes SQS queue, sends emails via SES.
- **client-service** — Java Spring Boot ECS. Manages bank clients. Listens to client-agent-reassignment SQS queue.
- **account-service** — Java Spring Boot ECS.
- **frontend** — React/Vite, served via CloudFront → S3.

Working directory: `project-2025-26-t2-project-2025-26t2-g1-t2/`

All Terraform lives in: `infrastructure/terraform/`
- Root orchestrator: `infrastructure/terraform/main.tf`
- Dev tfvars: `infrastructure/terraform/environments/dev/dev.tfvars`
- Modules: `infrastructure/terraform/modules/{auth,serverless,security,compute,cdn,data-layer,...}/`
- AWS profile: `itsa-g1t2`, region: `ap-southeast-1`, environment: `dev`
- Domain: `crm.itsag1t2.com`, Route53 zone: `itsag1t2.com`

---

## Architecture: Event-Driven Email Pipeline

```
User disables agent (Frontend → ALB → User Lambda)
        │
        ▼
  User Lambda publishes AgentDisabledReassignmentEvent
        │
        ▼
  SQS: client-agent-reassignment
        │
        ▼
  Client Service (ECS) reassigns clients, publishes per-client email notification
        │
        ▼
  SQS: email-notifications
        │
        ▼
  Email Lambda → SES → recipient inbox
```

---

## What Was Already Done (Do NOT Redo)

All Terraform changes below are already written and in the codebase.

### Changes Made to Terraform

**`modules/auth/main.tf`**
- Cognito group names fixed: `Admin` → `ADMIN`, `Agent` → `AGENT` (must match user-service `UserRole` enum)
- Added `ROOT_ADMIN` Cognito group

**`modules/serverless/main.tf`**
- Added `client-agent-reassignment` SQS queue + DLQ
- Added `cognito_app_client_id` variable
- Added to User Lambda env vars: `COGNITO_ISSUER_URI`, `COGNITO_JWKS_URI`, `COGNITO_AUDIENCE`, `DYNAMODB_TABLE_NAME`, `REASSIGNMENT_SQS_QUEUE_URL`, `SQS_REGION`, `AWS_REGION`

**`modules/serverless/variables.tf`**
- Added `cognito_app_client_id` variable

**`modules/serverless/outputs.tf`**
- Added `sqs_queue_reassignment_url` and `sqs_queue_reassignment_arn`

**`modules/security/main.tf`**
- User Lambda IAM: added Cognito actions (`AdminAddUserToGroup`, `AdminRemoveUserFromGroup`, `AdminEnableUser`, `AdminDeleteUser`, `AdminResetUserPassword`), `dynamodb:Scan`, `dynamodb:DeleteItem`, `sqs:SendMessage` on reassignment queue
- ECS Client Service IAM: added `sqs:ReceiveMessage`, `sqs:DeleteMessage`, `sqs:GetQueueAttributes` on reassignment queue
- Added `sqs_queue_reassignment_name` to security locals

**`modules/compute/main.tf` + `variables.tf`**
- Added `REASSIGNMENT_SQS_QUEUE_URL` env var to Client Service ECS task
- Added `sqs_queue_reassignment_url` variable

**`infrastructure/terraform/main.tf`**
- Passes `cognito_app_client_id` and `sqs_queue_reassignment_url` to relevant modules

---

## What Still Needs to Be Done

### Step 1 — Validate Terraform

```bash
cd infrastructure/terraform
terraform init
terraform validate
terraform plan -var-file=environments/dev/dev.tfvars
```

Fix any errors before applying.

---

### Step 2 — Apply Terraform

```bash
terraform apply -var-file=environments/dev/dev.tfvars
```

**⚠️ Warning on Cognito groups**: Apply will destroy old `Admin`/`Agent` groups and create `ADMIN`/`AGENT`/`ROOT_ADMIN`. Any existing users in the old groups need to be manually moved to the new groups in the Cognito console after apply.

---

### Step 3 — Deploy Lambda Code via Docker Image

Both User Lambda and Email Lambda currently run placeholder code. The correct approach is to use **container images** (not ZIP files), since Docker is already being used across the project.

#### Why container images over ZIP
- No file size limits
- Same Docker workflow already used for ECS services
- No `build.sh` script needed — standard `docker build` + `docker push`

#### What needs to be added to Terraform

**1. ECR repositories** for the two Lambdas (add to `modules/serverless/main.tf` or a suitable module):

```hcl
resource "aws_ecr_repository" "lambda_user" {
  name                 = "${var.project_name}-${var.environment}-lambda-user"
  image_tag_mutability = "MUTABLE"
  force_delete         = true

  image_scanning_configuration {
    scan_on_push = true
  }
}

resource "aws_ecr_repository" "lambda_email" {
  name                 = "${var.project_name}-${var.environment}-lambda-email"
  image_tag_mutability = "MUTABLE"
  force_delete         = true

  image_scanning_configuration {
    scan_on_push = true
  }
}
```

**2. Update Lambda function resources** to use container images:

```hcl
# User Lambda
resource "aws_lambda_function" "user" {
  function_name = local.lambda_user_name
  role          = var.iam_role_lambda_user_arn

  package_type = "Image"
  image_uri    = var.lambda_user_image_uri   # e.g. 276374573009.dkr.ecr.ap-southeast-1.amazonaws.com/...-lambda-user:latest
  publish      = true

  timeout     = 10
  memory_size = 128

  environment { ... }   # keep existing env vars
}

# Email Lambda — same pattern with var.lambda_email_image_uri
```

**3. Add variables** to `modules/serverless/variables.tf`:

```hcl
variable "lambda_user_image_uri" {
  description = "ECR image URI for User Lambda container"
  type        = string
}

variable "lambda_email_image_uri" {
  description = "ECR image URI for Email Lambda container"
  type        = string
}
```

**4. Add to `dev.tfvars`** (fill in after ECR repos are created and images are pushed):

```hcl
lambda_user_image_uri  = "276374573009.dkr.ecr.ap-southeast-1.amazonaws.com/itsa-testing-setup-dev-lambda-user:latest"
lambda_email_image_uri = "276374573009.dkr.ecr.ap-southeast-1.amazonaws.com/itsa-testing-setup-dev-lambda-email:latest"
```

#### Dockerfiles needed

**`user-service/Dockerfile.lambda`**:
```dockerfile
FROM public.ecr.aws/lambda/python:3.12
COPY requirements.txt .
RUN pip install -r requirements.txt --target "${LAMBDA_TASK_ROOT}"
COPY src/ ${LAMBDA_TASK_ROOT}/src/
CMD ["src.handler.handler"]
```

**`email-service/Dockerfile.lambda`**:
```dockerfile
FROM public.ecr.aws/lambda/python:3.12
COPY requirements.txt .
RUN pip install -r requirements.txt --target "${LAMBDA_TASK_ROOT}"
COPY src/ ${LAMBDA_TASK_ROOT}/src/
CMD ["src.handler.handler"]
```

#### Build + push commands (run after ECR repos exist)

```bash
# Authenticate Docker with ECR
aws ecr get-login-password --region ap-southeast-1 --profile itsa-g1t2 | \
  docker login --username AWS --password-stdin 276374573009.dkr.ecr.ap-southeast-1.amazonaws.com

# User Lambda
cd user-service
docker build -f Dockerfile.lambda -t itsa-testing-setup-dev-lambda-user .
docker tag itsa-testing-setup-dev-lambda-user:latest \
  276374573009.dkr.ecr.ap-southeast-1.amazonaws.com/itsa-testing-setup-dev-lambda-user:latest
docker push 276374573009.dkr.ecr.ap-southeast-1.amazonaws.com/itsa-testing-setup-dev-lambda-user:latest

# Email Lambda
cd ../email-service
docker build -f Dockerfile.lambda -t itsa-testing-setup-dev-lambda-email .
docker tag itsa-testing-setup-dev-lambda-email:latest \
  276374573009.dkr.ecr.ap-southeast-1.amazonaws.com/itsa-testing-setup-dev-lambda-email:latest
docker push 276374573009.dkr.ecr.ap-southeast-1.amazonaws.com/itsa-testing-setup-dev-lambda-email:latest
```

**Order**: Create ECR repos via Terraform first → build + push images → update Lambda functions via Terraform.

---

### Step 4 — SES Sender Email

#### For dev (already configured)
`ses_sender_email = "dominic.lau.2023@scis.smu.edu.sg"` in `dev.tfvars`.
After `terraform apply`, AWS sends a verification email — click the link. No DNS changes needed.

#### For prod (`noreply@scroogebank.com`)

This requires **domain-level SES verification**, which has the following prerequisites. Check each before starting:

| Prerequisite | How to check |
|---|---|
| Own / control `scroogebank.com` DNS | Check with your domain registrar |
| Route53 hosted zone for `scroogebank.com` exists | AWS Console → Route53 → Hosted zones |
| OR can add TXT/CNAME records at your registrar | Login to registrar |

If `scroogebank.com` is not a real registered domain you control, use `noreply@itsag1t2.com` instead (you already control `itsag1t2.com` since it's used for the app domain `crm.itsag1t2.com`).

Steps once prerequisites are met:
1. Update `prod.tfvars`: `ses_sender_email = "noreply@scroogebank.com"` (or `noreply@itsag1t2.com`)
2. `terraform apply` — creates `aws_ses_email_identity` for the address
3. For email-based verification: click the link in the inbox
4. For domain-based verification: add the TXT/CNAME records SES provides in AWS console → SES → Verified identities
5. Open an AWS Support ticket to request **SES sandbox removal** — required to send to any email address (not just verified ones)

#### SES sandbox limitation
By default AWS SES is in sandbox mode — emails can only be sent **to** verified addresses. Production use requires sandbox removal (AWS Support ticket, usually approved within 24h).

---

### Step 5 — Frontend Deployment Prerequisites

The Terraform CDN module creates the CloudFront distribution and S3 bucket but does **not** upload frontend files. Before the app is fully functional:

| Prerequisite | Status to check |
|---|---|
| Route53 hosted zone `itsag1t2.com` exists in AWS | AWS Console → Route53 |
| Domain registrar nameservers point to Route53 | Check registrar |
| ACM certificates validated (auto after `terraform apply` + DNS) | AWS Console → ACM |
| CloudFront distribution deployed | Created by `terraform apply` |
| Frontend S3 bucket exists | Created by `terraform apply` |
| Frontend built and uploaded to S3 | **Must be done manually** |
| CloudFront cache invalidated after upload | **Must be done manually** |

Frontend build + deploy:
```bash
cd frontend
npm run build
aws s3 sync dist/ s3://<frontend-bucket-name>/ --delete --profile itsa-g1t2
aws cloudfront create-invalidation --distribution-id <cf-dist-id> --paths "/*" --profile itsa-g1t2
```

Bucket name and CloudFront distribution ID are in `terraform output` after apply.

---

### Step 6 — Smoke Test

After all of the above:

1. Log in via Cognito hosted UI → get a JWT
2. Hit User Lambda via ALB:
   ```
   GET https://crm.itsag1t2.com/api/users
   Authorization: Bearer <token>
   ```
3. Create an agent → disable them → verify reassignment SQS event fires and Client Service processes it
4. Check CloudWatch log groups:
   - `/aws/lambda/itsa-testing-setup-dev-user`
   - `/aws/lambda/itsa-testing-setup-dev-email`

---

## Key File References

| What | Where |
|---|---|
| User Lambda source | `user-service/src/` |
| User Lambda handler entrypoint | `user-service/src/handler.py` (Mangum wraps FastAPI) |
| User Lambda business logic | `user-service/src/business/user_service.py` |
| User Lambda role enum (group names must match) | `user-service/src/models/user_entity.py` |
| Email Lambda source | `email-service/src/` |
| Email Lambda handler entrypoint | `email-service/src/handler.py` |
| Terraform root | `infrastructure/terraform/main.tf` |
| Terraform serverless module | `infrastructure/terraform/modules/serverless/main.tf` |
| Terraform security/IAM module | `infrastructure/terraform/modules/security/main.tf` |
| Terraform auth module | `infrastructure/terraform/modules/auth/main.tf` |
| Terraform compute module | `infrastructure/terraform/modules/compute/main.tf` |
| Terraform CDN module | `infrastructure/terraform/modules/cdn/main.tf` |
| Dev tfvars | `infrastructure/terraform/environments/dev/dev.tfvars` |

---

## Important Notes

- **Cognito group names must match exactly**: `ROOT_ADMIN`, `ADMIN`, `AGENT` — these match the `UserRole` enum values in `user-service/src/models/user_entity.py`
- **ROOT_ADMIN fixed userId**: `00000000-0000-0000-0000-000000000001` — seeded by `user-service/scripts/seed_root_admin.py` in local dev. In production, the ROOT_ADMIN user must be manually created in Cognito and added to the `ROOT_ADMIN` group.
- **SQS queue naming convention**: `{project_name}-{environment}-queue-{name}` e.g. `itsa-testing-setup-dev-queue-client-agent-reassignment`
- **DynamoDB users table**: Already defined in Terraform at `modules/data-layer/main.tf`. User Lambda reads/writes to it via `DYNAMODB_TABLE_NAME` env var.
- **Lambda image URI mutability**: Set `image_tag_mutability = "MUTABLE"` on ECR repos so you can push `:latest` without updating tfvars every deploy.
- **Lambda handler path**: `src.handler.handler` — this is the Python module path inside the container, matching `email-service/src/handler.py` and `user-service/src/handler.py`.
