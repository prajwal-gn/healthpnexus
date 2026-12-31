package in.healthpnexus.files;

import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Stops a read unless the patient is a linked adult who has given this clinician consent. */
@Component
public class ConsentGate {
    private static final Logger log = LoggerFactory.getLogger(ConsentGate.class);

    private final FhirDocuments fhir;
    private final AccessClient access;

    ConsentGate(FhirDocuments fhir, AccessClient access) {
        this.fhir = fhir;
        this.access = access;
    }

    void require(JwtAuthenticationToken auth, String patientId) {
        Map<String, Object> patient = fhir.patient(patientId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        String userId = linkedUser(patient);
        boolean allowed = userId != null && isAdult(patient.get("birthDate"))
                && access.mayReadRecord(auth.getToken().getTokenValue(), userId);
        log.info("document read patient={} by={} allowed={}", patientId, auth.getName(), allowed);
        if (!allowed) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    private static String linkedUser(Map<String, Object> patient) {
        if (patient.get("identifier") instanceof List<?> identifiers) {
            for (Object item : identifiers) {
                if (item instanceof Map<?, ?> id && "urn:healthpnexus:user-id".equals(id.get("system"))) {
                    return (String) id.get("value");
                }
            }
        }
        return null;
    }

    private static boolean isAdult(Object birthDate) {
        try {
            LocalDate born = LocalDate.parse(String.valueOf(birthDate));
            return Period.between(born, LocalDate.now(ZoneId.of("Asia/Kolkata"))).getYears() >= 18;
        } catch (DateTimeParseException e) {
            return false;
        }
    }
}
