package in.healthpnexus.emr;

import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.UUID;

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

@RestController
public class RecordController {
    private static final Logger log = LoggerFactory.getLogger(RecordController.class);

    record LinkRequest(String userId) {
    }

    private final FhirRecords records;
    private final AccessClient access;

    RecordController(FhirRecords records, AccessClient access) {
        this.records = records;
        this.access = access;
    }

    @PostMapping("/api/patients/{patientId}/login-link")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void link(JwtAuthenticationToken auth, @PathVariable String patientId, @RequestBody LinkRequest request) {
        String userId = uuid(request.userId());
        Map<String, Object> patient = load(patientId);
        if (FhirRecords.linkedUser(patient).isPresent() || records.isUserLinked(userId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        records.link(patient, userId);
        log.info("login linked patient={} by={}", patientId, auth.getName());
    }

    @GetMapping("/api/patients/{patientId}/record")
    Map<String, Object> read(JwtAuthenticationToken auth, @PathVariable String patientId) {
        Map<String, Object> patient = load(patientId);
        String userId = FhirRecords.linkedUser(patient).orElse(null);
        boolean allowed = userId != null && isAdult(patient.get("birthDate"))
                && access.mayReadRecord(auth.getToken().getTokenValue(), userId);
        log.info("record read patient={} by={} allowed={}", patientId, auth.getName(), allowed);
        if (!allowed) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        return Map.of("patient", patient, "encounters", records.encounters(patientId),
                "observations", records.observations(patientId));
    }

    private Map<String, Object> load(String patientId) {
        if (!patientId.matches("[A-Za-z0-9-]{1,64}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return records.patient(patientId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private static String uuid(String value) {
        try {
            return UUID.fromString(value == null ? "" : value).toString();
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }

    /** A missing or incomplete date of birth counts as not adult. */
    private static boolean isAdult(Object birthDate) {
        try {
            LocalDate born = LocalDate.parse(String.valueOf(birthDate));
            return Period.between(born, LocalDate.now(ZoneId.of("Asia/Kolkata"))).getYears() >= 18;
        } catch (DateTimeParseException e) {
            return false;
        }
    }
}
