CREATE TABLE client_agent_assignment_history (
    id BIGSERIAL PRIMARY KEY,
    client_id BIGINT NOT NULL REFERENCES client(client_id),
    agent_id VARCHAR(128) NOT NULL,
    start_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    end_at TIMESTAMPTZ,
    change_reason VARCHAR(64) NOT NULL,
    changed_by VARCHAR(255) NOT NULL,
    note TEXT,
    source_event_id VARCHAR(128) NOT NULL
);

CREATE UNIQUE INDEX uq_assignment_history_open_client
    ON client_agent_assignment_history (client_id)
    WHERE end_at IS NULL;

CREATE INDEX idx_assignment_history_client_start
    ON client_agent_assignment_history (client_id, start_at DESC);

CREATE INDEX idx_assignment_history_source_event
    ON client_agent_assignment_history (source_event_id);

