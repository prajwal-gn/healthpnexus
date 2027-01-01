ALTER TABLE clinic_staff ADD COLUMN role VARCHAR(20) DEFAULT 'clinician' NOT NULL;

CREATE TABLE patient_assignment (
    clinic_id  UUID NOT NULL,
    patient_id VARCHAR(64) NOT NULL,
    user_id    VARCHAR(64) NOT NULL,
    PRIMARY KEY (clinic_id, patient_id, user_id),
    FOREIGN KEY (clinic_id, patient_id) REFERENCES clinic_patient (clinic_id, patient_id),
    FOREIGN KEY (clinic_id, user_id) REFERENCES clinic_staff (clinic_id, user_id)
);

INSERT INTO patient_assignment (clinic_id, patient_id, user_id)
SELECT clinic_id, patient_id, clinician_id FROM clinic_patient WHERE clinician_id IS NOT NULL;
