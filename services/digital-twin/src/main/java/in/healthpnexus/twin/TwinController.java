package in.healthpnexus.twin;

import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class TwinController {
    private static final Logger log = LoggerFactory.getLogger(TwinController.class);

    private final FhirReader fhir;
    private final AccessClient access;

    TwinController(FhirReader fhir, AccessClient access) {
        this.fhir = fhir;
        this.access = access;
    }

    @GetMapping("/api/patients/{patientId}/twin")
    TwinBuilder.Twin twin(JwtAuthenticationToken auth, @PathVariable String patientId) {
        if (!patientId.matches("[A-Za-z0-9-]{1,64}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        Map<String, Object> patient = fhir.patient(patientId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        String userId = linkedUser(patient);
        boolean allowed = userId != null && isAdult(patient.get("birthDate"))
                && access.mayReadRecord(auth.getToken().getTokenValue(), userId);
        log.info("twin read patient={} by={} allowed={}", patientId, auth.getName(), allowed);
        if (!allowed) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        var visits = fhir.newest("Encounter", "date", patientId);
        var intakes = fhir.newest("QuestionnaireResponse", "authored", patientId);
        var orders = fhir.newest("ServiceRequest", "authored", patientId);
        var results = fhir.newest("Observation", "date", patientId);
        boolean complete = Stream.of(visits, intakes, orders, results).allMatch(FhirReader.Found::complete);
        return TwinBuilder.build(patientId, visits.resources(), intakes.resources(), orders.resources(),
                results.resources(), complete);
    }

    private static String linkedUser(Map<String, Object> patient) {
        if (patient.get("identifier") instanceof List<?> identifiers) {
            for (Object item : identifiers) {
                if (item instanceof Map<?, ?> identifier
                        && "urn:healthpnexus:user-id".equals(identifier.get("system"))) {
                    return (String) identifier.get("value");
                }
            }
        }
        return null;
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
