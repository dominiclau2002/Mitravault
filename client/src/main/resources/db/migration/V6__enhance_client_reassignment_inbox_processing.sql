ALTER TABLE client_reassignment_inbox
    ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    ADD COLUMN retry_count INT NOT NULL DEFAULT 0,
    ADD COLUMN next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    ADD COLUMN last_error TEXT;

ALTER TABLE client_reassignment_inbox
    ALTER COLUMN processed_at DROP NOT NULL;

ALTER TABLE client_reassignment_inbox
    ALTER COLUMN processed_at DROP DEFAULT;

CREATE INDEX idx_client_reassignment_inbox_due
    ON client_reassignment_inbox (status, next_attempt_at, event_id);
