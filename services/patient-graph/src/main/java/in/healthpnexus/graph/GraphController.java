package in.healthpnexus.graph;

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
public class GraphController {
    private static final Logger log = LoggerFactory.getLogger(GraphController.class);

    private final FhirReader fhir;
    private final AccessClient access;

    GraphController(FhirReader fhir, AccessClient access) {
        this.fhir = fhir;
        this.access = access;
    }

    @GetMapping("/api/patients/{patientId}/graph")
    GraphBuilder.Graph graph(JwtAuthenticationToken auth, @PathVariable String patientId) {
        if (!patientId.matches("[A-Za-z0-9-]{1,64}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        Map<String, Object> patient = fhir.patient(patientId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        String userId = linkedUser(patient);
        boolean allowed = userId != null && isAdult(patient.get("birthDate"))
                && access.mayReadRecord(auth.getToken().getTokenValue(), userId);
        log.info("graph read patient={} by={} allowed={}", patientId, auth.getName(), allowed);
        if (!allowed) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        var visits = fhir.search("Encounter", patientId);
        var intakes = fhir.search("QuestionnaireResponse", patientId);
        var impressions = fhir.search("ClinicalImpression", patientId);
        var orders = fhir.search("ServiceRequest", patientId);
        var results = fhir.search("Observation", patientId);
        boolean complete = Stream.of(visits, intakes, impressions, orders, results)
                .allMatch(FhirReader.Found::complete);
        return GraphBuilder.build(patient, visits.resources(), intakes.resources(), impressions.resources(),
                orders.resources(), results.resources(), complete);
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
