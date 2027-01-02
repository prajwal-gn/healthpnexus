package in.healthpnexus.emr;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Intake, assessments and addenda. There is no update or delete: corrections are addenda. */
@RestController
public class NoteController {
    private static final Logger log = LoggerFactory.getLogger(NoteController.class);

    record NewAssessment(String notes, String plan) {
    }

    record NewAddendum(String text) {
    }

    private final FhirNotes notes;
    private final FhirRecords records;
    private final AccessClient access;

    NoteController(FhirNotes notes, FhirRecords records, AccessClient access) {
        this.notes = notes;
        this.records = records;
        this.access = access;
    }

    @PostMapping("/api/patients/{patientId}/encounters/{encounterId}/intake")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, String> intake(JwtAuthenticationToken auth, @PathVariable String patientId,
                               @PathVariable String encounterId, @RequestBody Intake request) {
        Intake intake = validate(request);
        requireVisit(auth, patientId, encounterId);
        // The intake closes with the visit. Later information goes in an addendum.
        if (notes.isFinished(encounterId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        String id = notes.saveIntake(patientId, encounterId, auth.getName(), intake)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT));
        log.info("intake saved id={} patient={} by={}", id, patientId, auth.getName());
        return Map.of("id", id);
    }

    @PostMapping("/api/patients/{patientId}/encounters/{encounterId}/intake/addenda")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, String> intakeAddendum(JwtAuthenticationToken auth, @PathVariable String patientId,
                                       @PathVariable String encounterId, @RequestBody NewAddendum request) {
        String text = required(request.text(), 5000);
        requireVisit(auth, patientId, encounterId);
        String intakeId = notes.intakeId(encounterId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        String id = notes.saveIntakeAddendum(patientId, encounterId, intakeId, auth.getName(), text);
        log.info("intake addendum saved id={} patient={} by={}", id, patientId, auth.getName());
        return Map.of("id", id);
    }

    @PostMapping("/api/patients/{patientId}/encounters/{encounterId}/finish")
    Map<String, String> finish(JwtAuthenticationToken auth, @PathVariable String patientId,
                               @PathVariable String encounterId) {
        requireVisit(auth, patientId, encounterId);
        notes.finishVisit(encounterId);
        log.info("visit finished id={} patient={} by={}", encounterId, patientId, auth.getName());
        return Map.of("id", encounterId);
    }

    @PostMapping("/api/patients/{patientId}/encounters/{encounterId}/assessments")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, String> assessment(JwtAuthenticationToken auth, @PathVariable String patientId,
                                   @PathVariable String encounterId, @RequestBody NewAssessment request) {
        String text = required(request.notes(), 5000);
        String plan = text(request.plan(), 5000);
        requireVisit(auth, patientId, encounterId);
        String id = notes.saveAssessment(patientId, encounterId, auth.getName(), text, plan, null);
        log.info("assessment saved id={} patient={} by={}", id, patientId, auth.getName());
        return Map.of("id", id);
    }

    @PostMapping("/api/patients/{patientId}/assessments/{assessmentId}/addenda")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, String> addendum(JwtAuthenticationToken auth, @PathVariable String patientId,
                                 @PathVariable String assessmentId, @RequestBody NewAddendum request) {
        String text = required(request.text(), 5000);
        checkId(assessmentId);
        requireAccess(auth, patientId);
        if (!notes.isAssessmentOf(patientId, assessmentId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        String id = notes.saveAssessment(patientId, notes.visitOf(assessmentId), auth.getName(), text, "",
                assessmentId);
        log.info("addendum saved id={} patient={} by={}", id, patientId, auth.getName());
        return Map.of("id", id);
    }

    @GetMapping("/api/patients/{patientId}/encounters/{encounterId}/notes")
    Map<String, Object> read(JwtAuthenticationToken auth, @PathVariable String patientId,
                             @PathVariable String encounterId) {
        requireVisit(auth, patientId, encounterId);
        return notes.notes(encounterId);
    }

    private void requireVisit(JwtAuthenticationToken auth, String patientId, String encounterId) {
        checkId(encounterId);
        requireAccess(auth, patientId);
        if (!notes.isVisitOf(patientId, encounterId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    /** The same rule as for reading the record. */
    private void requireAccess(JwtAuthenticationToken auth, String patientId) {
        checkId(patientId);
        Map<String, Object> patient = records.patient(patientId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        String userId = FhirRecords.linkedUser(patient).orElse(null);
        boolean allowed = userId != null && RecordController.isAdult(patient.get("birthDate"))
                && access.mayReadRecord(auth.getToken().getTokenValue(), userId);
        log.info("note access patient={} by={} allowed={}", patientId, auth.getName(), allowed);
        if (!allowed) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    /** The limits only catch typing mistakes; they are not clinical ranges. */
    private static Intake validate(Intake i) {
        String complaint = required(i.complaint(), 500);
        String allergies = text(i.allergies(), 500);
        within(i.temperatureC(), 30, 45);
        within(i.pulse(), 20, 300);
        within(i.systolic(), 50, 300);
        within(i.diastolic(), 20, 200);
        within(i.oxygenSaturation(), 50, 100);
        within(i.weightKg(), 0.5, 500);
        if ((i.systolic() == null) != (i.diastolic() == null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        String tapeSite = text(i.waistTapeSite(), 100);
        within(i.waistCm(), 20, 300);
        within(i.previousWaistCm(), 20, 300);
        notBoth(i.waistCm() != null, i.waistCmMissing());
        notBoth(!tapeSite.isEmpty(), i.waistTapeSiteMissing());
        notBoth(i.previousWaistCm() != null, i.previousWaistCmMissing());
        LocalDate measured = i.waistMeasuredOn();
        // A date needs a value, and cannot be in the future.
        if (measured != null && (i.waistCm() == null
                || measured.isAfter(LocalDate.now(ZoneId.of("Asia/Kolkata"))))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return new Intake(complaint, i.temperatureC(), i.pulse(), i.systolic(), i.diastolic(),
                i.oxygenSaturation(), i.weightKg(), allergies, i.waistCm(), measured, tapeSite,
                i.previousWaistCm(), i.waistCmMissing(), i.waistTapeSiteMissing(), i.previousWaistCmMissing());
    }

    private static void notBoth(boolean hasValue, Intake.Missing reason) {
        if (hasValue && reason != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }

    private static void within(Number value, double min, double max) {
        if (value != null && (value.doubleValue() < min || value.doubleValue() > max)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }

    private static String required(String value, int max) {
        String text = text(value, max);
        if (text.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return text;
    }

    private static String text(String value, int max) {
        String text = value == null ? "" : value.strip();
        if (text.length() > max) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return text;
    }

    private static void checkId(String id) {
        if (!id.matches("[A-Za-z0-9-]{1,64}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }
}
