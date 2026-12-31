package in.healthpnexus.access;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Clinics, their clinicians and their patients. Being in a clinic grants nothing by itself, but
 * consent only works for a clinician who shares a clinic with the patient.
 */
@RestController
public class ClinicController {
    private static final Logger log = LoggerFactory.getLogger(ClinicController.class);

    record NewClinic(String name) {
    }

    record Assignment(UUID clinicianId) {
    }

    record StaffRole(String role) {
    }

    record ClinicName(UUID id, String name) {
    }

    private static final Set<String> ROLES =
            Set.of("front_desk", "nurse", "clinician", "lab_staff", "clinic_admin");

    record Patient(String patientId, String clinicianId) {
    }

    record Clinic(UUID id, String name, List<Patient> patients) {
    }

    private final JdbcClient db;

    private final AuditLog audit;

    ClinicController(JdbcClient db, AuditLog audit) {
        this.db = db;
        this.audit = audit;
    }

    @PostMapping("/api/admin/clinics")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String, UUID> create(Authentication auth, @RequestBody NewClinic request) {
        String name = request.name() == null ? "" : request.name().strip();
        if (name.isEmpty() || name.length() > 200) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        UUID id = UUID.randomUUID();
        try {
            db.sql("INSERT INTO clinic (id, name) VALUES (:id, :name)")
                    .param("id", id).param("name", name).update();
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        audit.add(auth.getName(), "clinic.create", id, null, null, true);
        log.info("clinic created id={} by={}", id, auth.getName());
        return Map.of("id", id);
    }

    @PutMapping("/api/admin/clinics/{clinicId}/staff/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void addStaff(Authentication auth, @PathVariable UUID clinicId, @PathVariable UUID userId,
                  @RequestBody(required = false) StaffRole request) {
        String role = request == null || request.role() == null ? null : request.role();
        if (role != null && !ROLES.contains(role)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        requireClinic(clinicId);
        if (count("SELECT COUNT(*) FROM clinician WHERE user_id = ?", userId.toString()) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        if (!isStaff(clinicId, userId)) {
            db.sql("INSERT INTO clinic_staff (clinic_id, user_id) VALUES (?, ?)")
                    .params(clinicId, userId.toString()).update();
        }
        if (role != null) {
            db.sql("UPDATE clinic_staff SET role = ? WHERE clinic_id = ? AND user_id = ?")
                    .params(role, clinicId, userId.toString()).update();
        }
        audit.add(auth.getName(), "clinic.staff_add", clinicId + "/" + userId, null, null, true);
        log.info("clinic staff added clinic={} user={} by={}", clinicId, userId, auth.getName());
    }

    /** Also removes this clinician from the clinic's patients. */
    @DeleteMapping("/api/admin/clinics/{clinicId}/staff/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void removeStaff(Authentication auth, @PathVariable UUID clinicId, @PathVariable UUID userId) {
        db.sql("UPDATE clinic_patient SET clinician_id = NULL WHERE clinic_id = ? AND clinician_id = ?")
                .params(clinicId, userId.toString()).update();
        db.sql("DELETE FROM patient_assignment WHERE clinic_id = ? AND user_id = ?")
                .params(clinicId, userId.toString()).update();
        db.sql("DELETE FROM clinic_staff WHERE clinic_id = ? AND user_id = ?")
                .params(clinicId, userId.toString()).update();
        audit.add(auth.getName(), "clinic.staff_remove", clinicId + "/" + userId, null, null, true);
        log.info("clinic staff removed clinic={} user={} by={}", clinicId, userId, auth.getName());
    }

    /** Adds the patient to the clinic, or changes the assigned clinician. */
    @PutMapping("/api/admin/clinics/{clinicId}/patients/{patientId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void addPatient(Authentication auth, @PathVariable UUID clinicId, @PathVariable String patientId,
                    @RequestBody Assignment request) {
        if (!patientId.matches("[A-Za-z0-9-]{1,64}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        requireClinic(clinicId);
        if (request.clinicianId() != null && !isStaff(clinicId, request.clinicianId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Not a clinician of this clinic");
        }
        String clinician = request.clinicianId() == null ? null : request.clinicianId().toString();
        // Replacing the main clinician ends the previous one's assignment.
        db.sql("""
                DELETE FROM patient_assignment WHERE clinic_id = ? AND patient_id = ? AND user_id <> ?
                AND user_id = (SELECT clinician_id FROM clinic_patient WHERE clinic_id = ? AND patient_id = ?)""")
                .params(clinicId, patientId, clinician == null ? "" : clinician, clinicId, patientId)
                .update();
        int updated = db.sql("UPDATE clinic_patient SET clinician_id = ? WHERE clinic_id = ? AND patient_id = ?")
                .params(clinician, clinicId, patientId).update();
        if (updated == 0) {
            db.sql("INSERT INTO clinic_patient (clinician_id, clinic_id, patient_id) VALUES (?, ?, ?)")
                    .params(clinician, clinicId, patientId).update();
        }
        if (clinician != null) {
            assign(clinicId, patientId, clinician);
        }
        audit.add(auth.getName(), "clinic.patient_save", clinicId, patientId, null, true);
        log.info("clinic patient saved clinic={} patient={} by={}", clinicId, patientId, auth.getName());
    }

    /** Assigns one more staff member to a patient of the clinic. */
    @PutMapping("/api/admin/clinics/{clinicId}/patients/{patientId}/assignments/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void addAssignment(Authentication auth, @PathVariable UUID clinicId, @PathVariable String patientId,
                       @PathVariable UUID userId) {
        if (count("SELECT COUNT(*) FROM clinic_patient WHERE clinic_id = ? AND patient_id = ?",
                clinicId, patientId) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        if (!isStaff(clinicId, userId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Not a member of this clinic");
        }
        assign(clinicId, patientId, userId.toString());
        audit.add(auth.getName(), "assignment.add", clinicId + "/" + userId, patientId, null, true);
    }

    @DeleteMapping("/api/admin/clinics/{clinicId}/patients/{patientId}/assignments/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void removeAssignment(Authentication auth, @PathVariable UUID clinicId, @PathVariable String patientId,
                          @PathVariable UUID userId) {
        db.sql("DELETE FROM patient_assignment WHERE clinic_id = ? AND patient_id = ? AND user_id = ?")
                .params(clinicId, patientId, userId.toString()).update();
        db.sql("""
                UPDATE clinic_patient SET clinician_id = NULL
                WHERE clinic_id = ? AND patient_id = ? AND clinician_id = ?""")
                .params(clinicId, patientId, userId.toString()).update();
        audit.add(auth.getName(), "assignment.remove", clinicId + "/" + userId, patientId, null, true);
    }

    /** The clinics a patient can give consent to. */
    @GetMapping("/api/clinics")
    List<ClinicName> all() {
        return db.sql("SELECT id, name FROM clinic ORDER BY name")
                .query((rs, row) -> new ClinicName(rs.getObject("id", UUID.class), rs.getString("name")))
                .list();
    }

    private void assign(UUID clinicId, String patientId, String userId) {
        if (count("SELECT COUNT(*) FROM patient_assignment WHERE clinic_id = ? AND patient_id = ? AND user_id = ?",
                clinicId, patientId, userId) == 0) {
            db.sql("INSERT INTO patient_assignment (clinic_id, patient_id, user_id) VALUES (?, ?, ?)")
                    .params(clinicId, patientId, userId).update();
        }
    }

    /** The signed-in clinician's clinics and their patients. */
    @GetMapping("/api/clinics/mine")
    List<Clinic> mine(Authentication auth) {
        return db.sql("""
                SELECT c.id, c.name FROM clinic c JOIN clinic_staff s ON s.clinic_id = c.id
                WHERE s.user_id = ? ORDER BY c.name""")
                .param(auth.getName())
                .query((rs, row) -> new Clinic(rs.getObject("id", UUID.class), rs.getString("name"), List.of()))
                .list().stream()
                .map(c -> new Clinic(c.id(), c.name(), patients(c.id(), auth.getName())))
                .toList();
    }

    /** Nurses see only the patients assigned to them. */
    private List<Patient> patients(UUID clinicId, String userId) {
        return db.sql("""
                SELECT p.patient_id, p.clinician_id FROM clinic_patient p
                JOIN clinic_staff s ON s.clinic_id = p.clinic_id AND s.user_id = ?
                WHERE p.clinic_id = ? AND (s.role <> 'nurse' OR EXISTS (
                    SELECT 1 FROM patient_assignment a
                    WHERE a.clinic_id = p.clinic_id AND a.patient_id = p.patient_id AND a.user_id = s.user_id))
                ORDER BY p.patient_id""")
                .params(userId, clinicId)
                .query((rs, row) -> new Patient(rs.getString("patient_id"), rs.getString("clinician_id")))
                .list();
    }

    private void requireClinic(UUID clinicId) {
        if (count("SELECT COUNT(*) FROM clinic WHERE id = ?", clinicId) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    private boolean isStaff(UUID clinicId, UUID userId) {
        return count("SELECT COUNT(*) FROM clinic_staff WHERE clinic_id = ? AND user_id = ?",
                clinicId, userId.toString()) > 0;
    }

    private int count(String sql, Object... params) {
        return db.sql(sql).params(params).query(Integer.class).single();
    }
}
