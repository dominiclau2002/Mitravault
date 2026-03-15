ALTER TABLE client
    DROP CONSTRAINT IF EXISTS uq_client_email;

CREATE UNIQUE INDEX uq_client_email_ci
    ON client (LOWER(email));

DROP INDEX IF EXISTS idx_client_agent_id;

CREATE INDEX idx_client_agent_id_client_id
    ON client (agent_id, client_id);
