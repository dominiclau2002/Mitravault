ALTER TABLE log_outbox
    ADD COLUMN next_attempt_at TIMESTAMPTZ;

UPDATE log_outbox
SET next_attempt_at = NOW()
WHERE next_attempt_at IS NULL;

ALTER TABLE log_outbox
    ALTER COLUMN next_attempt_at SET NOT NULL,
    ALTER COLUMN next_attempt_at SET DEFAULT NOW();

CREATE INDEX idx_log_outbox_next_attempt ON log_outbox(next_attempt_at, created_at);
