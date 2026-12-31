package in.healthpnexus.access;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.slf4j.MDC;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Appends audit entries. Nothing here updates or deletes them. Call it in the same transaction as
 * the change, so that both are saved or neither is.
 */
@Component
public class AuditLog {
    private final JdbcClient db;

    AuditLog(JdbcClient db) {
        this.db = db;
    }

    /** patientId is the record's id and patientUserId the patient's login; give whichever is known. */
    void add(String actorId, String action, Object recordId, String patientId, String patientUserId,
             boolean allowed) {
        String record = recordId == null ? null : recordId.toString();
        if (record != null && record.length() > 200) {
            record = record.substring(0, 200);
        }
        db.sql("""
                INSERT INTO audit_entry
                    (occurred_at, actor_id, action, record_id, patient_id, patient_user_id, allowed, request_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(OffsetDateTime.now(ZoneOffset.UTC), actorId, action, record, patientId, patientUserId,
                        allowed, MDC.get("requestId"))
                .update();
    }
}
