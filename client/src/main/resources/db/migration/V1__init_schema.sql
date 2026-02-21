CREATE TABLE client (
    client_id BIGSERIAL PRIMARY KEY,
    agent_id VARCHAR(128) NOT NULL,
    verification_status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    first_name VARCHAR(120) NOT NULL,
    last_name VARCHAR(120) NOT NULL,
    date_of_birth DATE,
    gender VARCHAR(32),
    email VARCHAR(255),
    phone VARCHAR(50),
    address VARCHAR(255),
    city VARCHAR(120),
    state VARCHAR(120),
    country VARCHAR(120),
    postal_code VARCHAR(20),
    CONSTRAINT uq_client_email UNIQUE (email),
    CONSTRAINT uq_client_phone UNIQUE (phone)
);

CREATE INDEX idx_client_agent_id ON client(agent_id);
