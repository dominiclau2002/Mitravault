CREATE TABLE email_outbox (
    id BIGSERIAL PRIMARY KEY,
    client_id BIGINT,
    recipient VARCHAR(255) NOT NULL,
    subject VARCHAR(255) NOT NULL,
    body TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    retry_count INT NOT NULL DEFAULT 0,
    last_error VARCHAR(4096),
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    dead_lettered BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX idx_email_outbox_pending
    ON email_outbox (dead_lettered, next_attempt_at, created_at);
