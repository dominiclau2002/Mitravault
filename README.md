# Scrooge Global Bank CRM

**Live:** https://itsag1t2.com/

A multi-microservice CRM system for Scrooge Global Bank, built on AWS. CRM staff (agents and admins) use the web frontend to manage bank client profiles, accounts, and transactions.

---

## Architecture

![AWS Architecture Diagram](docs/architecture.png)

**Flow summary:**

1. Users reach the CRM via the React frontend, served from S3 through CloudFront (protected by AWS WAF and Route 53).
2. On login, users authenticate with AWS Cognito and receive a JWT access token used on all subsequent requests.
3. CloudFront forwards API requests through an Internet Gateway → Application Load Balancer → backend services running in a private VPC across two availability zones (`ap-southeast-1a/b`).
4. The **Client Service** and **Account Service** run on ECS Fargate (primary + standby), backed by Aurora RDS with ElastiCache for reads.
5. The **User Service** runs as an AWS Lambda behind the ALB.
6. All services publish audit events to a shared SQS logging queue. The **Logging Lambda** consumes these and writes records to the Logs DynamoDB table.
7. Email notifications flow via SQS → Email Lambda → SES.
8. Transaction data is ingested from an external SFTP server via EventBridge-triggered Lambdas, stored in DynamoDB, and scanned by the **Anomaly Detection Lambda**. Flagged transactions are explained by the **AI Explainer Lambda** (Claude Haiku via Bedrock) and agents are alerted by email.

---

## Repository Structure

| Folder                       | Language / Framework         | What it does                                                                                                                                                                                        |
| ---------------------------- | ---------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `frontend/`                  | React 19, Vite, Tailwind CSS | CRM web app — login, client management, account management, user management, transaction views, fraud review                                                                                        |
| `client/`                    | Java 17, Spring Boot, Maven  | Manages bank client profiles. Backed by Aurora RDS (primary writer + standby reader). Publishes audit and email events via transactional outbox → SQS. Handles GDPR Article 17 erasure requests     |
| `account_service/`           | Java 17, Spring Boot, Gradle | Manages bank accounts linked to clients. Backed by DynamoDB. Publishes audit events to the shared SQS logging queue                                                                                 |
| `transaction/`               | Java 17, Spring Boot, Maven  | Transaction CRUD and fraud review workflows. Ingests transaction records from SFTP via EventBridge-triggered Lambdas, stores them in DynamoDB, and drives the fraud detection pipeline              |
| `user-service/`              | Python 3.12, FastAPI, Mangum | Manages CRM staff accounts (agents and admins). Runs as an AWS Lambda. Stores profiles in DynamoDB; identity and auth in Cognito                                                                    |
| `logging-lambda/`            | Python                       | Centralised audit logger. Triggered by SQS — consumes audit events from all services and writes records to the Logs DynamoDB table                                                                  |
| `audit-query-lambda/`        | Python                       | Read API for audit logs stored in DynamoDB. Exposes recent-log and per-client activity endpoints. Also handles GDPR audit-log erasure                                                               |
| `email-service/`             | Python                       | Email notification worker. In production: AWS Lambda triggered by SQS. Locally: Dockerised worker polling LocalStack SQS, sending via SES                                                           |
| `fraud-ai-explainer-lambda/` | Python                       | AI fraud explainer. Triggered when the Anomaly Detection Lambda flags a transaction. Uses Claude Haiku (AWS Bedrock) to generate a human-readable fraud explanation and alert the responsible agent |
| `metrics-checker-lambda/`    | Python                       | Health monitoring Lambda. Checks service actuator/health endpoints using machine-to-machine Cognito tokens and reports metrics                                                                      |
| `cognito-simulator/`         | Node.js                      | Local mock of AWS Cognito for development. Issues signed JWTs and serves a JWKS endpoint so services can validate tokens without a real AWS account                                                 |
| `infrastructure/`            | Terraform                    | Infrastructure-as-code for all AWS resources (VPC, ECS, RDS, DynamoDB, SQS, Lambda, Cognito, etc.)                                                                                                  |
| `k6/`                        | JavaScript (k6), Grafana     | Load and stress testing suite. Runs distributed k6 tests with a Grafana dashboard for result visualisation                                                                                          |
| `security/`                  | OWASP ZAP                    | Automated authenticated security scanning configuration using ZAP in Docker                                                                                                                         |
| `aws_backup_guide/`          | Markdown                     | Runbook for AWS Backup — how to monitor daily snapshots and restore data stores in an incident                                                                                                      |

---

## Cross-cutting Concerns

**Zero Trust / JWT auth** — Every service validates the Cognito-issued JWT on every request. No service trusts another without a valid token. In local development the `cognito-simulator` issues equivalent signed tokens so the same validation logic runs end-to-end.

**Audit logging** — All services write sanitised audit events to a shared SQS queue. The `logging-lambda` is the single consumer that persists records to DynamoDB, ensuring a consistent and tamper-resistant audit trail across the system. Sensitive fields (passwords, raw PII) are masked before any event is logged.

**GDPR compliance** — The `client` service implements Article 17 right-to-erasure (async delete + status tracking). The `audit-query-lambda` provides a corresponding audit-log erasure endpoint.

---

## Tech Stack Summary

| Layer             | Technology                                             |
| ----------------- | ------------------------------------------------------ |
| Frontend          | React 19, Vite, Tailwind CSS, React Router             |
| Backend (JVM)     | Java 17, Spring Boot 3, Maven / Gradle                 |
| Backend (Python)  | Python 3.12, FastAPI, Mangum, AWS Lambda               |
| Databases         | Aurora RDS (PostgreSQL), DynamoDB, ElastiCache (Redis) |
| Messaging         | Amazon SQS, EventBridge                                |
| Auth              | AWS Cognito (OAuth 2.0); MFA off in current deployment — see [Cognito MFA](#cognito-mfa-deployed-user-pool) |
| AI                | AWS Bedrock (Claude Haiku 4.5)                         |
| CDN / Edge        | CloudFront, Route 53, AWS WAF                          |
| Compute           | ECS Fargate, AWS Lambda                                |
| Storage           | S3                                                     |
| Email             | Amazon SES                                             |
| IaC               | Terraform                                              |
| Observability     | CloudWatch, AWS Backup                                 |
| Load testing      | k6, Grafana                                            |
| Security scanning | OWASP ZAP                                              |
| Local dev mocks   | LocalStack, cognito-simulator, moto                    |

---

_Each service folder contains its own README with setup and local run instructions._

---

## Testing the Current Setup

The live application is accessible at **https://itsag1t2.com/**. Login credentials and seed data values are listed in the **CS301 Project Report**.

---

### Role Hierarchy

There are 4 user roles. Each role can only manage one level below itself:

| Role         | Can create | Can manage clients/accounts |
| ------------ | ---------- | --------------------------- |
| `ROOT_ADMIN` | ADMIN only | No                          |
| `ADMIN`      | AGENT only | No                          |
| `AGENT`      | —          | Yes                         |

`ROOT_ADMIN` cannot be created via the UI — it is seeded once during deployment.

---

## Main features

### Feature: User Management

Log in as **ROOT_ADMIN** or **ADMIN** and navigate to **Users**.

**Create a new user — required fields:**

| Field      | Rules                                                                                        |
| ---------- | -------------------------------------------------------------------------------------------- |
| Email      | Valid email format. Must be unique across all users.                                         |
| First Name | Letters and spaces only, 2–50 characters.                                                    |
| Last Name  | Letters and spaces only, 2–50 characters.                                                    |
| Role       | `ADMIN` (if caller is ROOT_ADMIN) or `AGENT` (if caller is ADMIN). Cannot assign ROOT_ADMIN. |

A Cognito account is created and a temporary password is sent to the email. The new user must log in and change their password on first sign-in.

**Other operations:**

- **Edit** — Only first name and last name can be updated.
- **Disable** — Blocks login. If the user is an AGENT, their clients are automatically redistributed to other active agents.
- **Enable** — Restores login access.
- **Delete** — Permanently removes the user.
- **Reset password** — Triggers a new temporary password (ADMIN/ROOT_ADMIN only, one level down).

---

### Feature: Client Management

Log in as an **AGENT** and navigate to **Clients**.

**Create a new client — fields and validation rules:**

| Field         | Rules                                                                                                                                                                                              |
| ------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| First Name    | Letters and spaces only, 2–50 characters.                                                                                                                                                          |
| Last Name     | Letters and spaces only, 2–50 characters.                                                                                                                                                          |
| Date of Birth | `YYYY-MM-DD`. Client must be 18–100 years old.                                                                                                                                                     |
| Gender        | One of: `Male`, `Female`, `Non-binary`, `Prefer not to say` (case-insensitive).                                                                                                                    |
| Email         | Valid email format, max 254 characters. Must be unique across all clients.                                                                                                                         |
| Phone         | Digits only (strip `+` and spaces). Must match the dialling code and length for the given country. E.g. Singapore (`SG`): starts with `65`, 10 digits total. US: starts with `1`, 11 digits total. |
| Address       | Allowed characters: `A-Z a-z 0-9 space . , # ' ( ) / -`. Length 5–120.                                                                                                                             |
| City          | Unicode letters and separators (`. ' -`), max 80 characters.                                                                                                                                       |
| State         | Unicode letters, digits and separators, max 60 characters.                                                                                                                                         |
| Country       | Supported values: `SG`, `MY`, `ID`, `TH`, `PH`, `VN`, `IN`, `AU`, `US`, `CA`, `GB` (full names also accepted).                                                                                     |
| Postal Code   | Must match the country's format. E.g. SG: 6 digits. US: 5 digits or ZIP+4. UK: standard postcode format.                                                                                           |

Clients are always owned by the agent who created them. One agent cannot view or edit another agent's clients.

**Verification status workflow:**

```
NOT_VERIFIED → PENDING → VERIFIED
                       → REJECTED
```

Transitions can only move forward — no going backwards.

**GDPR operations (on any client record):**

- **Article 17 — Right to Erasure:** Triggers an async cascade delete of the client's profile, all accounts, all transactions, and all audit logs. Returns a job ID to track progress.
- **Article 20 — Data Portability:** Downloads a ZIP file containing `profile.json`, `accounts.json`, and `transactions.csv`.

---

### Feature: Account Management

Log in as an **AGENT**, open a client, and navigate to **Accounts**.

**Create a new account — required fields:**

| Field           | Rules                                                                                                                         |
| --------------- | ----------------------------------------------------------------------------------------------------------------------------- |
| Client ID       | Must be an existing client owned by the calling agent.                                                                        |
| Account Type    | One of: `CHECKING`, `SAVINGS`, `BUSINESS`, `INVESTMENT`, `OTHER`.                                                             |
| Account Status  | One of: `ACTIVE`, `INACTIVE`, `PENDING`, `CLOSED`.                                                                            |
| Initial Deposit | Numeric, greater than 0.                                                                                                      |
| Currency        | ISO 4217 code. Supported: `USD`, `EUR`, `GBP`, `SGD`, `MYR`, `IDR`, `THB`, `PHP`, `VND`, `INR`, `HKD`, `AUD`, and 40+ others. |
| Branch ID       | Integer.                                                                                                                      |

Agents can only view and delete accounts they created. A request for an account belonging to a different agent returns `404` (not `403`) to prevent information leakage.

---

### Feature: Transactions

**Creating a transaction** (AGENT):

| Field     | Rules                                                                               |
| --------- | ----------------------------------------------------------------------------------- |
| Client ID | Required, non-empty.                                                                |
| Type      | `D` (Deposit) or `W` (Withdrawal).                                                  |
| Amount    | Decimal, min `0.01`, max 2 decimal places, up to 15 integer digits.                 |
| Date      | `YYYY-MM-DD`. Cannot be a future date.                                              |
| Status    | One of: `COMPLETED`, `PENDING`, `FAILED`, `APPROVED`, `PENDING_REVIEW`, `REJECTED`. |
| Country   | ISO 3166-1 alpha-2 code (e.g. `SG`). Defaults to `SG` if omitted.                   |

**Transaction statuses:**

| Status           | Meaning                                               |
| ---------------- | ----------------------------------------------------- |
| `COMPLETED`      | Finalised, no fraud flag.                             |
| `PENDING`        | Awaiting processing.                                  |
| `PENDING_REVIEW` | Flagged by anomaly detection — agent action required. |
| `APPROVED`       | Cleared after fraud review.                           |
| `REJECTED`       | Blocked by agent after review.                        |
| `FAILED`         | Transaction failed.                                   |

**Admin views** (ADMIN / ROOT_ADMIN only):

- Full transaction list with cursor-based pagination.
- Global view: geographic flow visualisation aggregated by country, type, and amount.

---

### Feature: Fraud Review

Transactions flagged by the anomaly detection Lambda are assigned a risk score and set to `PENDING_REVIEW`. Agents review these under **Fraud Review**.

**Risk levels:**

| Score  | Level  |
| ------ | ------ |
| 0–33   | LOW    |
| 34–66  | MEDIUM |
| 67–100 | HIGH   |

**Triggered signals:** `Z_SCORE` (statistical outlier), `VELOCITY` (rapid frequency), `GEO_SHIFT` (impossible travel between countries).

Each flagged transaction also includes an AI-generated explanation from Claude Haiku (via AWS Bedrock).

**Resolve actions:**

| Action         | Outcome                                                          |
| -------------- | ---------------------------------------------------------------- |
| `APPROVE`      | Transaction status → `APPROVED` (fraud cleared).                 |
| `BLOCK`        | Transaction status → `REJECTED` (transaction blocked).           |
| `EMAIL_NOTIFY` | Client notified, transaction stays `PENDING` for further action. |

To test the fraud workflow manually, use `POST /api/v1/fraud/{id}/flag` with a `riskScore` and `signals` body to force a transaction into `PENDING_REVIEW`.

---

### Feature: Audit Logs

Visible on the **Dashboard** (Recent Activity).

- **ADMIN / ROOT_ADMIN:** Sees platform-wide audit logs for all clients.
- **AGENT:** Sees logs scoped to their own clients only.

Each log entry records the operation (`CREATE`, `READ`, `UPDATE`, `DELETE`), entity type, timestamp, and a change summary. Sensitive fields (email, phone, date of birth) are masked in the stored log.

---

## Cognito MFA (deployed user pool)

**Multi-factor authentication (MFA) is currently turned off** on the CRM’s AWS Cognito user pool (`itsa-testing-setup-dev-user-pool` in `ap-southeast-1`). Staff can **sign in with username and password only** and **do not** need to complete **email MFA verification** (or any other second factor) at login.

If the team **needs MFA enabled again** (e.g. require MFA or optional MFA, and email / authenticator methods), do it in the **AWS Console**:

1. Open **Amazon Cognito** → **User pools** → **`itsa-testing-setup-dev-user-pool`**.
2. Open the **Sign-in** tab.
3. Under **Multi-factor authentication**, choose **Edit**, then select the MFA enforcement and methods you want (for example **Require MFA** or **Optional MFA**) and save.

The console screen for editing MFA looks like this:

![Edit multi-factor authentication in Cognito: choose No MFA, Optional MFA, or Require MFA](docs/cognito-edit-mfa.png)

> **Note:** MFA is also defined in Terraform (`infrastructure/terraform/modules/auth/main.tf`). After changing MFA in the console, run `terraform plan` and either align the code with the console or revert the console to match Terraform so state does not drift.

---

## Deploying to a New Region

The entire infrastructure is managed by Terraform under `infrastructure/terraform/`. Moving to a new region (e.g., Hong Kong `ap-east-1`) is mostly a matter of updating a few variables and re-running Terraform.

### Prerequisites

- Terraform >= 1.10
- AWS CLI configured with a named profile pointing at the target account

### Step 1 — Bootstrap remote state (run once per account)

Create an S3 bucket in the new region to hold Terraform state, then create `infrastructure/terraform/environments/dev/backend.hcl`:

```bash
aws s3api create-bucket \
  --bucket <your-state-bucket> \
  --region <new-region> \
  --create-bucket-configuration LocationConstraint=<new-region> \
  --profile <your-profile>

aws s3api put-bucket-versioning \
  --bucket <your-state-bucket> \
  --versioning-configuration Status=Enabled \
  --profile <your-profile>
```

```hcl
# environments/dev/backend.hcl
bucket  = "<your-state-bucket>"
key     = "dev/terraform.tfstate"
region  = "<new-region>"
profile = "<your-aws-profile>"
```

### Step 2 — Update `dev.tfvars` for the new region

Copy `terraform.tfvars.example` to `environments/dev/dev.tfvars` and change the following:

| Variable                            | What to change                                                          |
| ----------------------------------- | ----------------------------------------------------------------------- |
| `aws_region`                        | New region code (e.g. `ap-east-1`)                                      |
| `availability_zones`                | AZs in the new region (e.g. `["ap-east-1a", "ap-east-1b"]`)             |
| `profile`                           | Your AWS CLI profile for the new account                                |
| `ses_sender_email`                  | Email to verify in SES in the new region                                |
| `callback_urls` / `logout_urls`     | Your new frontend URL                                                   |
| `domain_name` / `route53_zone_name` | New domain (or leave empty for CloudFront default)                      |
| `sftp_ec2_key_name`                 | EC2 key pair name **in the new region** (key pairs are region-specific) |

Everything else (CIDR blocks, instance sizes, schedule expressions) can stay the same.

> **Note:** AWS WAF for CloudFront is always provisioned in `us-east-1` regardless of your chosen region — this is an AWS requirement and is already handled in the Terraform code.

### Step 3 — Apply

```bash
cd infrastructure/terraform

terraform init -backend-config="environments/dev/backend.hcl"
terraform validate
terraform plan -out=tfplan -var-file="environments/dev/dev.tfvars"
terraform apply tfplan
```

### Step 4 — Post-apply manual steps

1. **SES verification** — check the inbox of `ses_sender_email` and click the AWS verification link. Email sending will not work until this is done.
2. **SFTP EC2 setup** — SSH into the provisioned EC2 instance and configure the SFTP user, chroot directories (`/upload`, `/upload/processed`), and password. Update the `sftp/credentials` secret in Secrets Manager.
3. **SNS alarm confirmation** — confirm the subscription email from AWS SNS for `alarm_email`.
4. **Build and deploy Lambda JARs** — run `mvn clean package -Plambda` in `transaction/` and set `lambda_sftp_fetch_jar_path` in `dev.tfvars` before re-applying the serverless module.
5. **Seed root admin** — run the user-service seed script to create the initial ROOT_ADMIN account in the new Cognito pool and DynamoDB table.
