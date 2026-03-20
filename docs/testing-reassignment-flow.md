# Testing the Agent Reassignment + Email Notification Flow

This guide verifies the full end-to-end flow:
1. Admin disables an agent via user-service
2. user-service publishes a reassignment event to SQS
3. client-service picks up the event and reassigns clients to the remaining active agent
4. Clients receive an email notifying them their agent changed
5. The receiving agent receives a summary email

---

## Prerequisites

Both service stacks must be running before you start.

**Terminal 1 — client-service stack** (PostgreSQL, LocalStack/SQS, MailHog, Redis):
```bash
cd client
docker compose up
```

**Terminal 2 — user-service stack** (DynamoDB, moto-server/Cognito, user-service):
```bash
cd user-service
docker compose up
```

Wait until both stacks are fully started:
- client-service: logs `Started ClientServiceApplication`
- user-service: logs `Application startup complete`

---

## Step 1 — Get an admin token

```bash
TOKEN=$(curl -s "http://localhost:9999/token?user=00000000-0000-0000-0000-000000000001&groups=ROOT_ADMIN" | jq -r .access_token)
```

Verify it worked (should print a long string starting with `eyJ`):
```bash
echo $TOKEN
```

---

## Step 2 — Create two agents

```bash
AGENT1_ID=$(curl -s -X POST http://localhost:8000/users -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" -d '{"email":"agent1@bank.com","firstName":"Alice","lastName":"Smith","role":"AGENT"}' | jq -r .userId)
echo "Agent1 ID: $AGENT1_ID"
```

```bash
curl -s -X POST http://localhost:8000/users -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" -d '{"email":"agent2@bank.com","firstName":"Bob","lastName":"Jones","role":"AGENT"}' | jq
```

Expected: both return a user object with `"status": "ACTIVE"`.

> If you see `"Email already in use"`, the agents already exist from a previous run. Retrieve their IDs instead:
> ```bash
> curl -s http://localhost:8000/users -H "Authorization: Bearer $TOKEN" | jq
> AGENT1_ID=<paste agent1 userId here>
> ```

---

## Step 3 — Get an agent token for agent1

```bash
AGENT_TOKEN=$(curl -s "http://localhost:9998/token?user=$AGENT1_ID&groups=AGENT" | jq -r .access_token)
```

---

## Step 4 — Create two clients owned by agent1

Check what phone numbers are already in the database to avoid uniqueness conflicts:
```bash
docker exec scrooge-postgres psql -U postgres -d scrooge_bank -c "SELECT email, phone FROM client;"
```

Use phone numbers and emails not shown in that output. The commands below use `+6577889900` and `+6566778899` — replace them if they are already taken.

```bash
curl -s -X POST http://localhost:8080/api/v1/clients -H "Authorization: Bearer $AGENT_TOKEN" -H "Content-Type: application/json" -d '{"firstName":"Jane","lastName":"Doe","email":"testclient1@example.com","dateOfBirth":"1990-01-01","gender":"Female","phone":"+6577889900","address":"123 Main Street","country":"SG","postalCode":"123456"}' | jq
```

```bash
curl -s -X POST http://localhost:8080/api/v1/clients -H "Authorization: Bearer $AGENT_TOKEN" -H "Content-Type: application/json" -d '{"firstName":"John","lastName":"Tan","email":"testclient2@example.com","dateOfBirth":"1985-06-15","gender":"Male","phone":"+6566778899","address":"456 Orchard Road","country":"SG","postalCode":"654321"}' | jq
```

Expected: both return `{"clientId": <number>}`. Note down both client IDs.

---

## Step 5 — Disable agent1 to trigger reassignment

```bash
curl -s -X PUT http://localhost:8000/users/$AGENT1_ID/disable -H "Authorization: Bearer $TOKEN" | jq
```

Expected: response shows `"status": "DISABLED"`.

---

## Step 6 — Check emails in MailHog

Open **http://localhost:8025** in your browser.

Within ~10 seconds you should see 3 new emails:

| To | Subject |
|----|---------|
| `agent2@bank.com` | New Clients Assigned to You |
| `testclient1@example.com` | Your CRM Agent Has Been Updated |
| `testclient2@example.com` | Your CRM Agent Has Been Updated |

The agent email says how many clients they received. The client emails inform them their CRM agent has changed.

---

## Step 7 — Verify clients were reassigned in the database

```bash
docker exec scrooge-postgres psql -U postgres -d scrooge_bank -c "SELECT client_id, agent_id, email FROM client WHERE client_id IN (5, 6);"
```

Replace `5, 6` with the client IDs from Step 4. The `agent_id` column should now show agent2's ID instead of agent1's.

---

## Cleanup (run after verifying it works)

Delete the test clients:
```bash
docker exec scrooge-postgres psql -U postgres -d scrooge_bank -c "DELETE FROM client_agent_assignment_history WHERE client_id IN (SELECT client_id FROM client WHERE email IN ('testclient1@example.com','testclient2@example.com'));"
docker exec scrooge-postgres psql -U postgres -d scrooge_bank -c "DELETE FROM client WHERE email IN ('testclient1@example.com','testclient2@example.com');"
```

Re-enable agent1 so it is ready for the next test run:
```bash
curl -s -X PUT http://localhost:8000/users/$AGENT1_ID/enable -H "Authorization: Bearer $TOKEN" | jq
```

Clear MailHog (click the trash icon in the MailHog UI, or restart the container):
```bash
docker restart scrooge-mailhog
```

---

## Transitioning to AWS (production)

The local setup replaces real AWS services with Docker equivalents. To go to production, swap each local service for its AWS counterpart — no application code changes are needed, only environment variables.

| Local (Docker) | AWS equivalent | What to change |
|---|---|---|
| LocalStack (SQS) | AWS SQS | Set `SQS_ENDPOINT` to blank; set `REASSIGNMENT_SQS_QUEUE_URL` to the real SQS queue URL |
| moto-server (Cognito admin ops) | AWS Cognito User Pool | Set `COGNITO_ENDPOINT` to blank; set `COGNITO_USER_POOL_ID` to your real pool ID |
| cognito-simulator (JWT issuance) | AWS Cognito User Pool | Set `COGNITO_JWKS_URI` and `COGNITO_ISSUER_URI` to your real Cognito pool URLs |
| MailHog (SMTP) | AWS SES | Set `MAIL_HOST` and `MAIL_PORT` to your SES SMTP endpoint; verify sender domain in SES |
| PostgreSQL (Docker) | AWS Aurora (PostgreSQL-compatible) | Set `DB_URL` to your Aurora cluster endpoint |
| DynamoDB local | AWS DynamoDB | Set `DYNAMODB_ENDPOINT` to blank; table must exist in AWS |

### Step-by-step

1. **Create the SQS queue in AWS**
   - Create a standard SQS queue named `client-agent-reassignment` in your chosen region
   - Set a Dead Letter Queue (DLQ) with `maxReceiveCount: 5` to catch malformed messages instead of retrying forever
   - Note the queue URL — it looks like `https://sqs.ap-southeast-1.amazonaws.com/<account-id>/client-agent-reassignment`

2. **Configure IAM permissions**
   - user-service (Lambda execution role): needs `sqs:SendMessage` on the queue
   - client-service (ECS task role): needs `sqs:ReceiveMessage`, `sqs:DeleteMessage`, `sqs:GetQueueAttributes` on the queue

3. **Configure AWS SES for email**
   - Verify the sender domain `scroogebank.com` (or use a verified email address for testing)
   - The `noreply@scroogebank.com` address used in the code must be a verified SES identity
   - Use the SES SMTP endpoint for your region as `MAIL_HOST` in client-service

4. **Update environment variables**

   For **user-service** (Lambda environment variables in Terraform/console):
   ```
   SQS_ENDPOINT=          (leave blank — boto3 uses real AWS)
   SQS_REGION=ap-southeast-1
   REASSIGNMENT_SQS_QUEUE_URL=https://sqs.ap-southeast-1.amazonaws.com/<account-id>/client-agent-reassignment
   COGNITO_ENDPOINT=      (leave blank — boto3 uses real AWS)
   COGNITO_USER_POOL_ID=ap-southeast-1_xxxxxxx
   ```

   For **client-service** (ECS task definition environment variables):
   ```
   SQS_ENDPOINT=          (leave blank — Spring uses real AWS)
   REASSIGNMENT_SQS_QUEUE_URL=https://sqs.ap-southeast-1.amazonaws.com/<account-id>/client-agent-reassignment
   COGNITO_ISSUER_URI=https://cognito-idp.ap-southeast-1.amazonaws.com/ap-southeast-1_xxxxxxx
   COGNITO_JWKS_URI=https://cognito-idp.ap-southeast-1.amazonaws.com/ap-southeast-1_xxxxxxx/.well-known/jwks.json
   MAIL_HOST=email-smtp.ap-southeast-1.amazonaws.com
   MAIL_PORT=587
   DB_URL=jdbc:postgresql://<aurora-cluster-endpoint>:5432/scrooge_bank
   ```

5. **Enable Cognito MFA** (required for production)
   - In the Cognito User Pool console, set `MFA: Required` and enable `Software token MFA (TOTP)`
   - Users will be forced to set up an authenticator app on first login

6. **Verify the flow in AWS**
   - Follow the same test steps in this guide, replacing `localhost:8000` with the user-service API Gateway URL and `localhost:8080` with the client-service ALB URL
   - Check AWS SQS console to confirm the message was delivered and deleted
   - Check AWS SES console to confirm emails were sent (or check CloudWatch logs)

---

## What is happening under the hood

```
PUT /users/{agentId}/disable
    → user-service disables agent in Cognito + DynamoDB
    → publishes SQS event: { disabledAgentId, replacementAgentIds, agentEmails }
        → client-service ReassignmentInboxPoller polls SQS every 5s
            → saves event to PostgreSQL inbox (prevents duplicate processing)
                → ReassignmentInboxProcessor calls ClientReassignmentService
                    → assigns each client to the least-loaded available agent
                    → sends email to each affected client
                    → sends summary email to each receiving agent
```
