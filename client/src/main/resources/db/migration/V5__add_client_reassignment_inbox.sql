CREATE TABLE client_reassignment_inbox (
    event_id VARCHAR(128) PRIMARY KEY,
    message_body TEXT NOT NULL,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    reassigned_count INT NOT NULL DEFAULT 0
);

