package in.healthpnexus.access;

import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** The clinicians a patient can choose from when giving consent. An admin keeps the list. */
@RestController
public class ClinicianController {
    private static final Logger log = LoggerFactory.getLogger(ClinicianController.class);

    record Details(String name, String speciality) {
    }

    record Clinician(String userId, String name, String speciality) {
    }

    private final JdbcClient db;

    private final AuditLog audit;

    ClinicianController(JdbcClient db, AuditLog audit) {
        this.db = db;
        this.audit = audit;
    }

    /** Adds a clinician, or updates the one already listed. */
    @PutMapping("/api/admin/clinicians/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void save(Authentication auth, @PathVariable UUID userId, @RequestBody Details details) {
        String name = text(details.name(), 200);
        String speciality = text(details.speciality(), 100);
        if (name.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        int updated = db.sql("UPDATE clinician SET name = :name, speciality = :speciality WHERE user_id = :id")
                .param("name", name)
                .param("speciality", speciality)
                .param("id", userId.toString())
                .update();
        if (updated == 0) {
            db.sql("INSERT INTO clinician (user_id, name, speciality) VALUES (:id, :name, :speciality)")
                    .param("id", userId.toString())
                    .param("name", name)
                    .param("speciality", speciality)
                    .update();
        }
        audit.add(auth.getName(), "clinician.save", userId, null, null, true);
        log.info("clinician saved id={} by={}", userId, auth.getName());
    }

    @GetMapping("/api/clinicians")
    List<Clinician> list() {
        // Staff who only hold other roles, such as nurses, cannot be given individual consent.
        return db.sql("""
                SELECT user_id, name, speciality FROM clinician c
                WHERE NOT EXISTS (SELECT 1 FROM clinic_staff s WHERE s.user_id = c.user_id)
                   OR EXISTS (SELECT 1 FROM clinic_staff s WHERE s.user_id = c.user_id AND s.role = 'clinician')
                ORDER BY name, user_id""")
                .query((rs, row) -> new Clinician(rs.getString("user_id"), rs.getString("name"),
                        rs.getString("speciality")))
                .list();
    }

    private static String text(String value, int max) {
        String text = value == null ? "" : value.strip();
        if (text.length() > max) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return text;
    }
}
