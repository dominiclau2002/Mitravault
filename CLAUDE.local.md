# Local Dev Notes (personal, not committed)

## Project context
See @project_resources/crm_features_summary.md for feature definitions.
See @project_resources/crm_architecture_flows.md for architecture flows.
See @project_resources/gdpr_requirements.md for GDPR rules that apply to all features.

## GDPR non-negotiables (apply everywhere)
- Never log raw PII — hash field values before writing to audit log
- Every DELETE must cascade across Aurora, DynamoDB, and S3
- DynamoDB tables must have TTL attributes for retention enforcement
- S3 buckets must have lifecycle rules configured
- Export endpoint required for data portability (Article 20)

## Services and how to run them

### client service (Feature 2 - bank customer CRUD, SOAP, PostgreSQL)
```bash
cd client
cp .env.example .env   # fill in DB_* and COGNITO_* values
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
# dev profile disables WS-Security keystore requirement
```
- PostgreSQL on localhost:5432, db: scrooge_bank
- Flyway runs migrations on startup (V1__init_schema.sql, V2__add_log_outbox.sql)
- Health: GET http://localhost:8080/actuator/health

### account_service (Feature 2 - bank account CRUD, SOAP, DynamoDB local)
```bash
cd account_service
docker-compose up
# starts dynamodb-local + account-service together
```

### cognito-simulator (local Cognito replacement)
```bash
cd cognito-simulator
npm install
node server.js
```
- Issues JWTs using local private.pem/public.pem keys
- Point COGNITO_ISSUER_URI and COGNITO_JWKS_URI at this simulator for local dev

### frontend
```bash
cd frontend
npm install
npm run dev
```

### LocalStack (for SQS audit logging locally)
```bash
docker run --rm -p 4566:4566 localstack/localstack
# then set LOG_SQS_QUEUE_URL=http://localhost:4566/000000000000/client-audit-log
# and LOG_SQS_ENDPOINT=http://localhost:4566 in client/.env
```

## What is built vs not built
| Feature | Service | Status |
|---------|---------|--------|
| Feature 1 - User management (agents/admins) | user-service/ (Python Lambda + REST/FastAPI + DynamoDB) | NOT BUILT |
| Feature 2 - Client CRUD (bank customers) | client/ | Implemented |
| Feature 2 - Account CRUD | account_service/ | Implemented |
| Feature 3 - Audit logging | Lambda + DynamoDB | Partially (outbox built, Lambda TBD) |
| Frontend users feature | frontend/src/features/users/ | Shell only |

## Current focus
Building Feature 1: User Management (CRM agents/admins)
See @project_resources/user_management_plan.md for implementation plan.
