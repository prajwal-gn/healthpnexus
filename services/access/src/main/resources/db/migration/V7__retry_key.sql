-- One row for each create that was sent with an Idempotency-Key.
CREATE TABLE retry_key (
    token      VARCHAR(64) PRIMARY KEY,
    body_hash  VARCHAR(64) NOT NULL,
    record_id  UUID NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);
