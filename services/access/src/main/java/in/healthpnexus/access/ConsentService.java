package in.healthpnexus.access;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ConsentService {
    private final JdbcClient db;

    private final PatientRecords records;

    private final AuditLog audit;

    public ConsentService(JdbcClient db, PatientRecords records, AuditLog audit) {
        this.db = db;
        this.audit = audit;
        this.records = records;
    }

    @Transactional
    public Consent grant(String patientId, String granteeId, Purpose purpose, DataScope scope, int validDays) {
        OffsetDateTime now = now();
        Consent consent = new Consent(UUID.randomUUID(), patientId, granteeId, purpose, scope,
                now.plusDays(validDays), null);
        db.sql("""
                INSERT INTO consent (id, patient_id, grantee_id, purpose, data_scope, created_at, expires_at)
                VALUES (:id, :patient, :grantee, :purpose, :scope, :created, :expires)""")
                .param("id", consent.id())
                .param("patient", patientId)
                .param("grantee", granteeId)
                .param("purpose", purpose.name())
                .param("scope", scope.name())
                .param("created", now)
                .param("expires", consent.expiresAt())
                .update();
        audit.add(patientId, "consent.grant", consent.id(), null, patientId, true);
        return consent;
    }

    public List<Consent> listFor(String patientId) {
        return db.sql("SELECT * FROM consent WHERE patient_id = :patient ORDER BY created_at DESC")
                .param("patient", patientId)
                .query((rs, row) -> map(rs))
                .list();
    }

    /**
     * Also withdraws every other consent for the same clinician, purpose and scope, so that
     * a repeated grant cannot keep access open. Returns false if this patient has no active
     * consent with that id.
     */
    @Transactional
    public boolean withdraw(String patientId, UUID id) {
        boolean withdrawn = db.sql("""
                UPDATE consent SET withdrawn_at = :now
                WHERE patient_id = :patient AND withdrawn_at IS NULL
                  AND (grantee_id, purpose, data_scope) IN (
                      SELECT grantee_id, purpose, data_scope FROM consent
                      WHERE id = :id AND patient_id = :patient AND withdrawn_at IS NULL)""")
                .param("now", now())
                .param("id", id)
                .param("patient", patientId)
                .update() > 0;
        if (withdrawn) {
            audit.add(patientId, "consent.withdraw", id, null, patientId, true);
        }
        return withdrawn;
    }

    /** Denies unless an active consent matches and both are in one clinic. Every decision is recorded. */
    @Transactional
    public boolean check(String requesterId, String patientId, Purpose purpose, DataScope scope) {
        OffsetDateTime now = now();
        Optional<UUID> consentId = db.sql("""
                SELECT id FROM consent
                WHERE patient_id = :patient AND grantee_id = :grantee AND purpose = :purpose
                  AND (data_scope = :scope OR data_scope = 'EVERYTHING')
                  AND withdrawn_at IS NULL AND expires_at > :now
                LIMIT 1""")
                .param("patient", patientId)
                .param("grantee", requesterId)
                .param("purpose", purpose.name())
                .param("scope", scope.name())
                .param("now", now)
                .query((rs, row) -> rs.getObject("id", UUID.class))
                .optional();
        boolean allowed = consentId.isPresent() && sharesClinic(requesterId, patientId);

        db.sql("""
                INSERT INTO access_decision
                    (requester_id, patient_id, purpose, data_scope, allowed, consent_id, decided_at)
                VALUES (:requester, :patient, :purpose, :scope, :allowed, :consent, :now)""")
                .param("requester", requesterId)
                .param("patient", patientId)
                .param("purpose", purpose.name())
                .param("scope", scope.name())
                .param("allowed", allowed)
                .param("consent", consentId.orElse(null))
                .param("now", now)
                .update();
        audit.add(requesterId, "access.check", consentId.orElse(null), null, patientId, allowed);
        return allowed;
    }

    private boolean sharesClinic(String clinicianId, String patientUserId) {
        return records.recordId(patientUserId)
                .map(recordId -> db.sql("""
                        SELECT COUNT(*) FROM clinic_staff s
                        JOIN clinic_patient p ON p.clinic_id = s.clinic_id
                        WHERE s.user_id = :clinician AND p.patient_id = :record""")
                        .param("clinician", clinicianId)
                        .param("record", recordId)
                        .query(Integer.class)
                        .single() > 0)
                .orElse(false);
    }

    private static OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }

    private static Consent map(ResultSet rs) throws SQLException {
        return new Consent(
                rs.getObject("id", UUID.class),
                rs.getString("patient_id"),
                rs.getString("grantee_id"),
                Purpose.valueOf(rs.getString("purpose")),
                DataScope.valueOf(rs.getString("data_scope")),
                rs.getObject("expires_at", OffsetDateTime.class),
                rs.getObject("withdrawn_at", OffsetDateTime.class));
    }
}
