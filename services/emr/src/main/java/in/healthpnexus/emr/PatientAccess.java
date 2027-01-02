package in.healthpnexus.emr;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** The rule for writing to a record, and reading its notes: the same as for reading the record. */
@Component
class PatientAccess {
    private static final Logger log = LoggerFactory.getLogger(PatientAccess.class);

    private final FhirRecords records;
    private final AccessClient access;

    PatientAccess(FhirRecords records, AccessClient access) {
        this.records = records;
        this.access = access;
    }

    /** A refusal looks like an unknown patient, so that it does not reveal who exists. */
    void require(JwtAuthenticationToken auth, String patientId) {
        if (!patientId.matches("[A-Za-z0-9-]{1,64}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        Map<String, Object> patient = records.patient(patientId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        String userId = FhirRecords.linkedUser(patient).orElse(null);
        boolean allowed = userId != null && RecordController.isAdult(patient.get("birthDate"))
                && access.mayReadRecord(auth.getToken().getTokenValue(), userId);
        log.info("patient access patient={} by={} allowed={}", patientId, auth.getName(), allowed);
        if (!allowed) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }
}
