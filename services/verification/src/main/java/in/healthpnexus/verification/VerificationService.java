package in.healthpnexus.verification;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class VerificationService {
    private static final Logger log = LoggerFactory.getLogger(VerificationService.class);

    private final JdbcClient jdbc;
    private final DraftFactsClient draftFacts;
    private final DocumentsClient documents;
    private final FhirResults fhir;

    public VerificationService(JdbcClient jdbc, DraftFactsClient draftFacts,
                               DocumentsClient documents, FhirResults fhir) {
        this.jdbc = jdbc;
        this.draftFacts = draftFacts;
        this.documents = documents;
        this.fhir = fhir;
    }

    public List<VerificationCase> listForPatient(String patientId, String token) {
        // Draft Facts refuses this call unless the patient's consent is in place.
        List<DraftFact> drafts = draftFacts.getDrafts(patientId, token);
        for (DraftFact draft : drafts) {
            importOnce(patientId, draft);
        }
        List<VerificationCase> cases = jdbc.sql("""
                SELECT * FROM verification_case
                WHERE patient_id = :patientId
                ORDER BY created_at DESC, id DESC""")
                .param("patientId", patientId)
                .query(VerificationCase.class)
                .list();
        // Repeat any decision that Draft Facts did not receive earlier.
        for (VerificationCase c : cases) {
            boolean stale = drafts.stream()
                    .anyMatch(d -> d.id().equals(c.draftFactId()) && "draft".equals(d.status()));
            if (stale) {
                tellDraftFacts(c, token);
            }
        }
        return cases;
    }

    private void importOnce(String patientId, DraftFact draft) {
        boolean known = jdbc.sql("""
                SELECT COUNT(*) FROM verification_case
                WHERE patient_id = :patientId AND draft_fact_id = :draftId""")
                .param("patientId", patientId)
                .param("draftId", draft.id())
                .query(Integer.class)
                .single() > 0;
        if (known) {
            return;
        }
        try {
            jdbc.sql("""
                    INSERT INTO verification_case
                        (patient_id, draft_fact_id, document_id, original_test, original_value, original_unit)
                    VALUES (:patientId, :draftId, :documentId, :test, :value, :unit)""")
                    .param("patientId", patientId)
                    .param("draftId", draft.id())
                    .param("documentId", draft.document_id())
                    .param("test", draft.test())
                    .param("value", draft.value())
                    .param("unit", draft.unit())
                    .update();
        } catch (DuplicateKeyException e) {
            log.debug("draft {} was imported by another request", draft.id());
        }
    }

    public VerificationCase getCaseForPatient(String patientId, Long id, String token) {
        VerificationCase found = jdbc.sql("""
                SELECT * FROM verification_case
                WHERE id = :id AND patient_id = :patientId""")
                .param("id", id)
                .param("patientId", patientId)
                .query(VerificationCase.class)
                .optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        draft(found, token);
        return found;
    }

    public List<VerificationEvent> getHistory(Long verificationId) {
        return jdbc.sql("""
                SELECT id, verification_id AS "verificationId", action, clinician_id AS "clinicianId",
                       reason, previous_value AS "previousValue", new_value AS "newValue",
                       created_at AS "createdAt"
                FROM verification_event
                WHERE verification_id = :id
                ORDER BY created_at ASC, id ASC""")
                .param("id", verificationId)
                .query(VerificationEvent.class)
                .list();
    }

    /** The case is marked approved only if the FHIR record accepts the result. */
    @Transactional
    public VerificationCase approve(String patientId, Long id, String clinicianId, String token,
                                    boolean patientMatches, LocalDate collectedOn, String reason,
                                    String reviewedValue, String reviewedUnit) {
        if (!patientMatches || collectedOn == null
                || collectedOn.isAfter(LocalDate.now(ZoneId.of("Asia/Kolkata")))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Confirm the patient and give the collection date");
        }
        if (reviewedValue == null || reviewedUnit == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Send the value and unit you reviewed");
        }
        VerificationCase before = getCaseForPatient(patientId, id, token);
        if (!documents.isCurrent(patientId, before.documentId(), token)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A newer version of the report exists");
        }
        // This update also locks the row until the transaction ends.
        move(id, "APPROVED");
        VerificationCase current = getCaseForPatient(patientId, id, token);
        DraftFact draft = draft(current, token);

        String value = Objects.requireNonNullElse(current.correctedValue(), current.originalValue());
        String unit = Objects.requireNonNullElse(current.correctedUnit(), current.originalUnit());
        // Someone else may have corrected the result after this clinician last saw it.
        if (!value.equals(reviewedValue) || !unit.equals(reviewedUnit)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The result changed. Review it again");
        }
        boolean sameUnit = unit.equals(current.originalUnit());
        boolean corrected = current.correctedValue() != null;

        fhir.save(new VerifiedResult(id, patientId, current.documentId(), current.originalTest(),
                new BigDecimal(value), unit,
                sameUnit ? decimal(draft.reference_low()) : null,
                sameUnit ? decimal(draft.reference_high()) : null,
                collectedOn, clinicianId,
                corrected ? current.originalValue() + " " + current.originalUnit() : null));

        insertEvent(id, "APPROVED", clinicianId, reason, current.originalValue(), value);
        return getCaseForPatient(patientId, id, token);
    }

    @Transactional
    public VerificationCase reject(String patientId, Long id, String clinicianId, String token, String reason) {
        VerificationCase current = getCaseForPatient(patientId, id, token);
        move(id, "REJECTED");
        insertEvent(id, "REJECTED", clinicianId, reason, current.originalValue(), null);
        return getCaseForPatient(patientId, id, token);
    }

    @Transactional
    public VerificationCase correct(String patientId, Long id, String correctedValue, String correctedUnit,
                                    String clinicianId, String token, String reason) {
        if (correctedValue == null || !correctedValue.matches("[0-9]{1,12}(\\.[0-9]{1,6})?")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Corrected value must be a number");
        }
        if (correctedUnit != null && (correctedUnit.isBlank() || correctedUnit.length() > 20)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid unit");
        }
        VerificationCase current = getCaseForPatient(patientId, id, token);
        move(id, "CORRECTION_PENDING");
        jdbc.sql("""
                UPDATE verification_case
                SET corrected_value = :value, corrected_unit = :unit
                WHERE id = :id""")
                .param("value", correctedValue)
                .param("unit", correctedUnit)
                .param("id", id)
                .update();
        insertEvent(id, "CORRECTED", clinicianId, reason,
                Objects.requireNonNullElse(current.correctedValue(), current.originalValue()), correctedValue);
        return getCaseForPatient(patientId, id, token);
    }

    /** Best effort, after the decision is saved; listing the cases repeats it if it fails. */
    public void tellDraftFacts(VerificationCase decided, String token) {
        if (!"APPROVED".equals(decided.status()) && !"REJECTED".equals(decided.status())) {
            return;
        }
        try {
            draftFacts.setStatus(decided.patientId(), decided.draftFactId(),
                    decided.status().toLowerCase(), token);
        } catch (ResponseStatusException e) {
            log.warn("Draft Facts not updated for case {}: {}", decided.id(), e.getStatusCode());
        }
    }

    private DraftFact draft(VerificationCase c, String token) {
        return draftFacts.getDrafts(c.patientId(), token).stream()
                .filter(d -> d.id().equals(c.draftFactId()) && d.document_id().equals(c.documentId()))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private void move(Long id, String status) {
        int updated = jdbc.sql("""
                UPDATE verification_case
                SET status = :status, updated_at = CURRENT_TIMESTAMP
                WHERE id = :id AND status IN ('PENDING', 'CORRECTION_PENDING')""")
                .param("status", status)
                .param("id", id)
                .update();
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This case is already decided");
        }
    }

    private void insertEvent(Long id, String action, String clinicianId, String reason,
                             String previousValue, String newValue) {
        jdbc.sql("""
                INSERT INTO verification_event
                    (verification_id, action, clinician_id, reason, previous_value, new_value)
                VALUES (:id, :action, :clinician, :reason, :previous, :next)""")
                .param("id", id)
                .param("action", action)
                .param("clinician", clinicianId)
                .param("reason", reason)
                .param("previous", previousValue)
                .param("next", newValue)
                .update();
    }

    private static BigDecimal decimal(String text) {
        return text == null ? null : new BigDecimal(text);
    }
}
