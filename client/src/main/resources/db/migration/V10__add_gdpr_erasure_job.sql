CREATE TABLE gdpr_erasure_job (
    erasure_request_id VARCHAR(64) PRIMARY KEY,
    client_id BIGINT NOT NULL,
    agent_id VARCHAR(128) NOT NULL,
    status VARCHAR(32) NOT NULL,
    accounts_status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    transactions_status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    audit_logs_status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    client_status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    attempt_count INT NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_error TEXT,
    jwt_token TEXT,
    dead_lettered BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    completed_at TIMESTAMPTZ
);

CREATE INDEX idx_gdpr_erasure_job_due
    ON gdpr_erasure_job (status, next_attempt_at, created_at);

CREATE INDEX idx_gdpr_erasure_job_dead_lettered
    ON gdpr_erasure_job (dead_lettered);

CREATE INDEX idx_gdpr_erasure_job_client_agent
    ON gdpr_erasure_job (client_id, agent_id, created_at DESC);
