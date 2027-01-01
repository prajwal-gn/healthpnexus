CREATE TABLE audit_entry (
    seq             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    occurred_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    actor_id        VARCHAR(64) NOT NULL,
    action          VARCHAR(40) NOT NULL,
    record_id       VARCHAR(200),
    patient_id      VARCHAR(64),
    patient_user_id VARCHAR(64),
    allowed         BOOLEAN NOT NULL,
    request_id      VARCHAR(64)
);

CREATE INDEX audit_patient ON audit_entry (patient_id);
CREATE INDEX audit_patient_user ON audit_entry (patient_user_id);
