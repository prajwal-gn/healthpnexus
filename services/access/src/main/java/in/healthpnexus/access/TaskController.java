package in.healthpnexus.access;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Tasks between clinicians about a patient. A task gives no access to the patient's data, so the
 * title should not contain clinical details.
 */
@RestController
public class TaskController {
    private static final Logger log = LoggerFactory.getLogger(TaskController.class);

    record NewTask(String title, String patientId, UUID assigneeId, LocalDate dueOn) {
    }

    record Task(UUID id, String title, String patientId, String creatorId, String assigneeId,
                LocalDate dueOn, String status) {
    }

    private final JdbcClient db;
    private final ConsentService consents;
    private final PatientRecords records;

    private final AuditLog audit;
    private final TransactionTemplate transaction;
    private final RetryKeys retries;

    TaskController(JdbcClient db, ConsentService consents, PatientRecords records, AuditLog audit,
                   PlatformTransactionManager transactions, RetryKeys retries) {
        this.retries = retries;
        this.audit = audit;
        // Not @Transactional: a refused create must still keep the access check in the log.
        this.transaction = new TransactionTemplate(transactions);
        this.db = db;
        this.consents = consents;
        this.records = records;
    }

    @PostMapping("/api/tasks")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, UUID> create(Authentication auth, @RequestBody NewTask request,
                             HttpServletRequest http, HttpServletResponse response) {
        String title = request.title() == null ? "" : request.title().strip();
        if (title.isEmpty() || title.length() > 200 || request.assigneeId() == null || request.dueOn() == null
                || request.patientId() == null || !request.patientId().matches("[A-Za-z0-9-]{1,64}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        requireAccess(auth.getName(), request.patientId());
        String assignee = request.assigneeId().toString();
        int shared = db.sql("""
                SELECT COUNT(*) FROM clinic_staff s
                JOIN clinic_patient p ON p.clinic_id = s.clinic_id
                WHERE s.user_id = ? AND p.patient_id = ?""")
                .params(assignee, request.patientId())
                .query(Integer.class)
                .single();
        if (shared == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The assignee is not in the patient's clinic");
        }
        return Map.of("id", retries.once(http, response, auth.getName(), request,
                () -> save(auth.getName(), title, assignee, request)));
    }

    private UUID save(String creator, String title, String assignee, NewTask request) {
        UUID id = UUID.randomUUID();
        transaction.executeWithoutResult(status -> {
            db.sql("""
                    INSERT INTO task (id, title, patient_id, creator_id, assignee_id, due_on, status, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, 'OPEN', ?)""")
                    .params(id, title, request.patientId(), creator, assignee, request.dueOn(),
                            OffsetDateTime.now(ZoneOffset.UTC))
                    .update();
            audit.add(creator, "task.create", id, request.patientId(), null, true);
        });
        log.info("task created id={} patient={} by={}", id, request.patientId(), creator);
        return id;
    }

    /** Tasks the signed-in clinician created or has to do, earliest due date first. */
    @GetMapping("/api/tasks")
    List<Task> list(Authentication auth) {
        return db.sql("""
                SELECT * FROM task WHERE creator_id = ? OR assignee_id = ?
                ORDER BY due_on, created_at""")
                .params(auth.getName(), auth.getName())
                .query((rs, row) -> new Task(rs.getObject("id", UUID.class), rs.getString("title"),
                        rs.getString("patient_id"), rs.getString("creator_id"), rs.getString("assignee_id"),
                        rs.getObject("due_on", LocalDate.class), rs.getString("status")))
                .list();
    }

    @PostMapping("/api/tasks/{id}/done")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void done(Authentication auth, @PathVariable UUID id) {
        Task task = list(auth).stream().filter(t -> t.id().equals(id)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (!task.assigneeId().equals(auth.getName())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        // The status condition lets only one request finish the task.
        int updated = db.sql("UPDATE task SET status = 'DONE', done_at = ? WHERE id = ? AND status = 'OPEN'")
                .params(OffsetDateTime.now(ZoneOffset.UTC), id)
                .update();
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        audit.add(auth.getName(), "task.done", id, task.patientId(), null, true);
        log.info("task done id={} by={}", id, auth.getName());
    }

    /** The same rule as for reading the record: an adult with a login, consent and a shared clinic. */
    private void requireAccess(String clinicianId, String patientId) {
        PatientRecords.Patient patient = records.find(patientId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (patient.userId() == null || !isAdult(patient.birthDate())
                || !consents.check(clinicianId, patient.userId(), Purpose.TREATMENT, DataScope.EVERYTHING)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    private static boolean isAdult(String birthDate) {
        try {
            return Period.between(LocalDate.parse(birthDate), LocalDate.now(ZoneId.of("Asia/Kolkata")))
                    .getYears() >= 18;
        } catch (DateTimeParseException e) {
            return false;
        }
    }
}
