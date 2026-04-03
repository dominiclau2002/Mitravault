package com.scrooge.transaction.outbox;

import lombok.Builder;
import lombok.Getter;

/**
 * Represents one row in the {@code transaction_outbox} DynamoDB table.
 *
 * <p>Written atomically alongside the transaction record via
 * {@code TransactWriteItems}. The {@link OutboxPollerHandler} Lambda
 * scans for {@code PENDING} entries, publishes their {@code payload}
 * to the SQS logging queue, then marks them {@code PROCESSED}.
 *
 * <p>Schema:
 * <pre>
 *   outbox_id   (S, PK) — log UUID (also used as log_id by the logging Lambda)
 *   created_at  (S, SK) — epoch-ms timestamp string
 *   transaction_id (S)  — FK to transactions table
 *   client_id   (S)     — for filtering / debugging
 *   agent_id    (S)     — nullable
 *   payload     (S)     — JSON ready to send to SQS (matches logging-lambda schema)
 *   status      (S)     — PENDING | PROCESSED
 *   attempts    (N)     — incremented on each publish attempt; poller stops at 5
 * </pre>
 */
@Getter
@Builder
public class OutboxEntry {
    private final String outboxId;
    private final String createdAt;
    private final String transactionId;
    private final String clientId;
    private final String agentId;
    private final String payload;
    private final String status;
    private final int attempts;
}
