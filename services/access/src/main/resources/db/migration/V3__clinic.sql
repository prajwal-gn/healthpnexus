CREATE TABLE clinic (
    id   UUID PRIMARY KEY,
    name VARCHAR(200) NOT NULL UNIQUE
);

CREATE TABLE clinic_staff (
    clinic_id UUID NOT NULL REFERENCES clinic (id),
    user_id   VARCHAR(64) NOT NULL REFERENCES clinician (user_id),
    PRIMARY KEY (clinic_id, user_id)
);

CREATE TABLE clinic_patient (
    clinic_id    UUID NOT NULL REFERENCES clinic (id),
    patient_id   VARCHAR(64) NOT NULL,
    clinician_id VARCHAR(64),
    PRIMARY KEY (clinic_id, patient_id)
);
