# Email Lambda — Integration Guide

How to send emails from any service (ECS, Lambda, etc.) through the shared email pipeline.

---

## Architecture overview

```
Your service
    │
    │  SendMessage  (JSON: to / subject / body)
    ▼
SQS  itsa-testing-setup-dev-queue-email-notifications
    │
    │  SQS trigger (batch size 10)
    ▼
AWS Lambda  itsa-testing-setup-dev-email
    │
    │  ses:SendEmail  (from: noreply@scroogebank.com)
    ▼
AWS SES  →  recipient inbox
```

**Your service** puts a JSON message onto the SQS queue — that is the only thing you need to do. The rest is handled for you.

**SQS** acts as the buffer between your service and the email lambda. This means your service never calls SES directly and never blocks waiting for email delivery. If the lambda is slow or temporarily down, messages queue up and are processed when it recovers.

**The email Lambda** (`itsa-testing-setup-dev-email`) is already deployed and running. It is triggered automatically by SQS in batches of up to 10 messages. For each message it calls AWS SES to deliver the email. If a message fails to process, it is logged and skipped — it will not block delivery of other messages in the same batch.

**AWS SES** handles the actual sending. All emails go out from `noreply@scroogebank.com`. In sandbox mode only verified recipient addresses can receive mail — see the SES sandbox note at the bottom of this guide.

---

## SQS message format

Each message body must be a JSON object with exactly three string fields:

```json
{
  "to":      "recipient@example.com",
  "subject": "Your subject line",
  "body":    "Plain-text email body.\n\nRegards,\nScrooge Global Bank CRM"
}
```

| Field     | Type   | Required | Notes                          |
|-----------|--------|----------|--------------------------------|
| `to`      | string | yes      | Recipient address verified in SES (sandbox) or any address (production) |
| `subject` | string | yes      | Email subject line             |
| `body`    | string | yes      | Plain-text body; `\n` for newlines |

---

## Queue details

| Environment | Queue URL |
|-------------|-----------|
| Production  | `https://sqs.ap-southeast-1.amazonaws.com/<account-id>/itsa-testing-setup-dev-queue-email-notifications` |
| Local dev   | `http://localhost:4566/000000000000/email-notifications` |

The production queue URL can be retrieved via:

```bash
aws sqs get-queue-url \
  --queue-name itsa-testing-setup-dev-queue-email-notifications \
  --region ap-southeast-1
```

---

## Required environment variables

| Variable            | Local dev value                                              | Production value        |
|---------------------|--------------------------------------------------------------|-------------------------|
| `EMAIL_SQS_QUEUE_URL` | `http://localhost:4566/000000000000/email-notifications`   | Full SQS HTTPS URL above |
| `SQS_REGION`        | `ap-southeast-1`                                             | `ap-southeast-1`        |
| `SQS_ENDPOINT`      | `http://localhost:4566`                                      | _(leave unset)_         |
| `AWS_ACCESS_KEY_ID` | `test`                                                       | From IAM role / env     |
| `AWS_SECRET_ACCESS_KEY` | `test`                                                   | From IAM role / env     |
| `AWS_REGION`        | `ap-southeast-1`                                             | `ap-southeast-1`        |

In production on ECS/Lambda the AWS credentials come from the task/execution role automatically — you only need to set `EMAIL_SQS_QUEUE_URL` and `SQS_REGION`.

---

## Integration approaches

### Option A — Direct publish (simple, best-effort)

Suitable for services where losing an email is acceptable (e.g., non-critical notifications). The message is sent synchronously in the same thread as the business operation.

**Java / Spring Boot (AWS SDK v2)**

Add the dependency if not already present:

```xml
<!-- pom.xml -->
<dependency>
    <groupId>software.amazon.awssdk</groupId>
    <artifactId>sqs</artifactId>
</dependency>
```

```java
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;
import java.util.Map;

// Inject SqsClient and ObjectMapper (both are already beans in the client service)
public void sendEmail(String to, String subject, String body) {
    String queueUrl = System.getenv("EMAIL_SQS_QUEUE_URL");
    if (queueUrl == null || queueUrl.isBlank()) {
        return; // queue not configured — no-op
    }
    try {
        String payload = objectMapper.writeValueAsString(Map.of(
            "to",      to,
            "subject", subject,
            "body",    body
        ));
        sqsClient.sendMessage(SendMessageRequest.builder()
            .queueUrl(queueUrl)
            .messageBody(payload)
            .build());
    } catch (Exception e) {
        log.error("Failed to queue email for {}: {}", to, e.getMessage());
        // do not rethrow — email failure must not break the business operation
    }
}
```

The `client` service's `EmailNotificationPublisher` is the reference implementation of this pattern:
`client/src/main/java/com/scrooge/clientservice/service/EmailNotificationPublisher.java`

**Python / Lambda**

```python
import boto3, json, os

def send_email(to: str, subject: str, body: str) -> None:
    queue_url = os.environ["EMAIL_SQS_QUEUE_URL"]
    kwargs = {"region_name": os.environ.get("SQS_REGION", "ap-southeast-1")}
    endpoint = os.environ.get("SQS_ENDPOINT", "")
    if endpoint:
        kwargs["endpoint_url"] = endpoint
    sqs = boto3.client("sqs", **kwargs)
    sqs.send_message(
        QueueUrl=queue_url,
        MessageBody=json.dumps({"to": to, "subject": subject, "body": body}),
    )
```

---

### Option B — Transactional outbox (durable, at-least-once)

Suitable when the email must not be lost even if the service crashes or the SQS call fails. The email intent is persisted atomically with the business database write; a background scheduler drains it.

This pattern is fully implemented in the `client` service. Copy the relevant pieces:

| File | Purpose |
|------|---------|
| `EmailOutboxEntity.java` | JPA entity for the `email_outbox` table |
| `EmailOutboxRepository.java` | Spring Data repo + `findNextPendingBatch` query |
| `EmailOutboxService.java` | `enqueueClientLifecycleEmail(clientId, to, subject, body)` — call inside `@Transactional` business methods |
| `EmailOutboxPublisher.java` | Scheduled publisher that drains the outbox via `EmailTransport` |
| `EmailTransport.java` / `EmailNotificationPublisher.java` | Transport interface + SQS implementation |
| `db/migration/V*__create_email_outbox_table.sql` | Flyway migration for the outbox table |

**When to use outbox vs. direct publish**

| Concern | Direct publish | Outbox |
|---------|----------------|--------|
| Simplicity | ✅ | ❌ requires DB table + scheduler |
| Email survives service crash | ❌ | ✅ |
| Email sent exactly with DB commit | ❌ | ✅ |
| Retry on SQS failure | ❌ | ✅ exponential backoff |

---

## Local development setup

The local stack simulates the full pipeline using LocalStack (SQS + SES) and a polling worker.

### 1 — Start the client stack (provides LocalStack)

```bash
cd client
docker compose up -d
```

This starts LocalStack and automatically creates the `email-notifications` queue and verifies the `noreply@scroogebank.com` SES sender identity (see `client/localstack/init/10-create-queues.sh`).

### 2 — Start the email worker

```bash
cd email-service
docker compose up --build
```

The worker polls `email-notifications` on LocalStack and calls the same `handler.py` used by Lambda in production.

### 3 — Set env vars in your service

```bash
EMAIL_SQS_QUEUE_URL=http://localhost:4566/000000000000/email-notifications
SQS_ENDPOINT=http://localhost:4566
SQS_REGION=ap-southeast-1
AWS_ACCESS_KEY_ID=test
AWS_SECRET_ACCESS_KEY=test
AWS_REGION=ap-southeast-1
```

See `client/.env.example` for a complete example.

### 4 — Trigger an email and verify delivery

Trigger whatever business operation sends the email in your service. Then check the worker logs:

```bash
docker logs -f scrooge-email-worker
```

You should see:

```
Email sent to recipient@example.com
```

LocalStack's SES mock accepts and discards the email — no real email is delivered in local dev.

---

## Production IAM permissions

The ECS task role or Lambda execution role for your service needs:

```json
{
  "Effect": "Allow",
  "Action": "sqs:SendMessage",
  "Resource": "arn:aws:sqs:ap-southeast-1:<account-id>:itsa-testing-setup-dev-queue-email-notifications"
}
```

The email Lambda itself already has `ses:SendEmail` permission — you only need `sqs:SendMessage` from the calling service.

---

## Verifying delivery in production

Check Lambda CloudWatch logs:

```bash
aws logs tail /aws/lambda/itsa-testing-setup-dev-email \
  --follow \
  --region ap-southeast-1
```

A successful delivery logs:

```
Email sent to recipient@example.com
```

A failed record is logged and skipped (non-fatal), so it will not block other messages in the same SQS batch.

---

## SES sandbox note

AWS SES is in sandbox mode until production access is approved. In sandbox:
- **Only verified email addresses** can be used as recipients.
- To verify an address: `aws ses verify-email-identity --email-address you@example.com --region ap-southeast-1`
- The sender `noreply@scroogebank.com` is already verified.
- In production (after SES sandbox removal) any recipient address works.
