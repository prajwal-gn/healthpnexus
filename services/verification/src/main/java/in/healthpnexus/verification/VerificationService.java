

package in.healthpnexus.verification;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class VerificationService {

    private final JdbcClient jdbc;
    private final DraftFactsClient draftFactsClient;

    public VerificationService(
            JdbcClient jdbc,
            DraftFactsClient draftFactsClient) {
        this.jdbc = jdbc;
        this.draftFactsClient = draftFactsClient;
    }

    public List<VerificationCase> listForPatient(
            String patientId,
            String bearerToken) {

        // Retrieve drafts through the authenticated Draft Facts API.
        List<DraftFact> drafts =
                draftFactsClient.getDrafts(patientId, bearerToken);

        // Import each draft only once.
        for (DraftFact draft : drafts) {
            jdbc.sql("""
                INSERT INTO verification_case (
                    patient_id,
                    draft_fact_id,
                    document_id,
                    original_test,
                    original_value,
                    original_unit
                )
                VALUES (
                    :patientId,
                    :draftFactId,
                    :documentId,
                    :test,
                    :value,
                    :unit
                )
                ON CONFLICT (patient_id, draft_fact_id) DO NOTHING
                """)
                .param("patientId", patientId)
                .param("draftFactId", draft.id())
                .param("documentId", draft.document_id())
                .param("test", draft.test())
                .param("value", draft.value())
                .param("unit", draft.unit())
                .update();
        }

        return jdbc.sql("""
            SELECT *
            FROM verification_case
            WHERE patient_id = :patientId
            ORDER BY created_at DESC
            """)
            .param("patientId", patientId)
            .query(VerificationCase.class)
            .list();
    }

    public VerificationCase getCase(Long id) {

        return jdbc.sql("""
            SELECT *
            FROM verification_case
            WHERE id = :id
            """)
            .param("id", id)
            .query(VerificationCase.class)
            .optional()
            .orElseThrow(() -> new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Verification case not found"
            ));
    }
    public VerificationCase getCaseForPatient(
            String patientId,
            Long id,
            String bearerToken) {

        VerificationCase verificationCase = jdbc.sql("""
            SELECT *
            FROM verification_case
            WHERE id = :id
              AND patient_id = :patientId
            """)
            .param("id", id)
            .param("patientId", patientId)
            .query(VerificationCase.class)
            .optional()
            .orElseThrow(() -> new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Verification case not found"
            ));

        List<DraftFact> drafts =
                draftFactsClient.getDrafts(patientId, bearerToken);

        boolean draftExists = drafts.stream().anyMatch(draft ->
                draft.id().equals(verificationCase.draftFactId())
                && draft.document_id().equals(verificationCase.documentId())
        );

        if (!draftExists) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Draft fact is no longer available for this patient"
            );
        }

        return verificationCase;
    }
    public List<VerificationEvent> getHistory(Long verificationId) {

        getCase(verificationId);

        return jdbc.sql("""
            SELECT
                id,
                verification_id AS "verificationId",
                action,
                clinician_id AS "clinicianId",
                reason,
                previous_value AS "previousValue",
                new_value AS "newValue",
                created_at AS "createdAt"
            FROM verification_event
            WHERE verification_id = :verificationId
            ORDER BY created_at ASC, id ASC
            """)
            .param("verificationId", verificationId)
            .query(VerificationEvent.class)
            .list();
    }

    @Transactional
    public VerificationCase approve(
            Long id,
            String clinicianId,
            String reason) {

        VerificationCase current = getCase(id);

        int updated = jdbc.sql("""
            UPDATE verification_case
            SET status = 'APPROVED',
                updated_at = now()
            WHERE id = :id
              AND status IN ('PENDING', 'CORRECTION_PENDING')
            """)
            .param("id", id)
            .update();

        if (updated == 0) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "This case cannot be approved in its current status"
            );
        }

        String approvedValue = current.correctedValue() != null
                ? current.correctedValue()
                : current.originalValue();

        insertEvent(
                id,
                "APPROVED",
                clinicianId,
                reason,
                current.originalValue(),
                approvedValue
        );

        return getCase(id);
    }

    @Transactional
    public VerificationCase reject(
            Long id,
            String clinicianId,
            String reason) {

        VerificationCase current = getCase(id);

        int updated = jdbc.sql("""
            UPDATE verification_case
            SET status = 'REJECTED',
                updated_at = now()
            WHERE id = :id
              AND status IN ('PENDING', 'CORRECTION_PENDING')
            """)
            .param("id", id)
            .update();

        if (updated == 0) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "This case cannot be rejected in its current status"
            );
        }

        insertEvent(
                id,
                "REJECTED",
                clinicianId,
                reason,
                current.originalValue(),
                null
        );

        return getCase(id);
    }

    @Transactional
    public VerificationCase correct(
            Long id,
            String correctedValue,
            String correctedUnit,
            String clinicianId,
            String reason) {

        if (correctedValue == null || correctedValue.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Corrected value is required"
            );
        }

        VerificationCase current = getCase(id);

        int updated = jdbc.sql("""
            UPDATE verification_case
            SET corrected_value = :correctedValue,
                corrected_unit = :correctedUnit,
                status = 'CORRECTION_PENDING',
                updated_at = now()
            WHERE id = :id
              AND status IN ('PENDING', 'CORRECTION_PENDING')
            """)
            .param("id", id)
            .param("correctedValue", correctedValue)
            .param("correctedUnit", correctedUnit)
            .update();

        if (updated == 0) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "This case cannot be corrected in its current status"
            );
        }

        insertEvent(
                id,
                "CORRECTED",
                clinicianId,
                reason,
                current.correctedValue() != null
                        ? current.correctedValue()
                        : current.originalValue(),
                correctedValue
        );

        return getCase(id);
    }


    private void insertEvent(
            Long verificationId,
            String action,
            String clinicianId,
            String reason,
            String previousValue,
            String newValue) {

        jdbc.sql("""
            INSERT INTO verification_event (
                verification_id,
                action,
                clinician_id,
                reason,
                previous_value,
                new_value
            )
            VALUES (
                :verificationId,
                :action,
                :clinicianId,
                :reason,
                :previousValue,
                :newValue
            )
            """)
            .param("verificationId", verificationId)
            .param("action", action)
            .param("clinicianId", clinicianId)
            .param("reason", reason)
            .param("previousValue", previousValue)
            .param("newValue", newValue)
            .update();
    }
}
