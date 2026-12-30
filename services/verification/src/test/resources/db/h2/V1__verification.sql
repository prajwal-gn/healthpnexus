

CREATE TABLE verification_case (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    patient_id VARCHAR(64) NOT NULL,
    draft_fact_id BIGINT NOT NULL,
    document_id VARCHAR(64) NOT NULL,
    original_test TEXT NOT NULL,
    original_value TEXT NOT NULL,
    original_unit TEXT NOT NULL,
    corrected_value TEXT,
    corrected_unit TEXT,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),

    CONSTRAINT verification_status_check
        CHECK (status IN (
            'PENDING',
            'CORRECTION_PENDING',
            'APPROVED',
            'REJECTED'
        )),

    CONSTRAINT verification_draft_unique
        UNIQUE (patient_id, draft_fact_id)
);

CREATE TABLE verification_event (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    verification_id BIGINT NOT NULL
        REFERENCES verification_case(id),
    action VARCHAR(20) NOT NULL,
    clinician_id VARCHAR(128) NOT NULL,
    reason TEXT,
    previous_value TEXT,
    new_value TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),

    CONSTRAINT verification_action_check
        CHECK (action IN (
            'SUBMITTED',
            'APPROVED',
            'REJECTED',
            'CORRECTED'
        ))
);

CREATE INDEX verification_patient_idx
    ON verification_case(patient_id);

CREATE INDEX verification_status_idx
    ON verification_case(status);

CREATE INDEX verification_history_idx
    ON verification_event(verification_id, created_at);
