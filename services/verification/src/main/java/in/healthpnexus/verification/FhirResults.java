package in.healthpnexus.verification;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

/** Writes approved results to the FHIR record, with where they came from. */
@Component
public class FhirResults {
    static final String CASE_SYSTEM = "urn:healthpnexus:verification-case";
    private static final ParameterizedTypeReference<Map<String, Object>> JSON =
            new ParameterizedTypeReference<>() { };

    private final RestClient fhir;

    FhirResults(@Value("${fhir.base-url}") String baseUrl) {
        this.fhir = Remote.client(baseUrl).mutate()
                .defaultHeader("X-FHIR-Key", System.getenv().getOrDefault("FHIR_API_KEY", ""))
                .build();
    }

    /** Saves Observation and Provenance together. A retry does not create a second copy. */
    public void save(VerifiedResult result) {
        Map<String, Object> existing = Remote.call(() -> fhir.get()
                .uri("/Observation?identifier={token}", CASE_SYSTEM + "|" + result.caseId())
                .header("Cache-Control", "no-cache")
                .retrieve().body(JSON));
        if (existing.get("entry") instanceof List<?> entries && !entries.isEmpty()) {
            Map<?, ?> saved = (Map<?, ?>) ((Map<?, ?>) entries.get(0)).get("resource");
            if (!same(saved, result)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "A different result is already recorded for this case");
            }
            return;
        }
        Remote.call(() -> fhir.post().uri("")
                .contentType(MediaType.parseMediaType("application/fhir+json"))
                .body(transaction(result))
                .retrieve().toBodilessEntity());
    }

    private static boolean same(Map<?, ?> saved, VerifiedResult result) {
        Map<?, ?> quantity = (Map<?, ?>) saved.get("valueQuantity");
        return result.value().compareTo(new java.math.BigDecimal(String.valueOf(quantity.get("value")))) == 0
                && result.unit().equals(quantity.get("unit"))
                && result.collectedOn().toString().equals(saved.get("effectiveDateTime"));
    }

    static Map<String, Object> observation(VerifiedResult result) {
        Map<String, Object> resource = new LinkedHashMap<>();
        resource.put("resourceType", "Observation");
        resource.put("identifier", List.of(Map.of("system", CASE_SYSTEM, "value", String.valueOf(result.caseId()))));
        resource.put("status", "final");
        resource.put("category", List.of(Map.of("coding", List.of(Map.of(
                "system", "http://terminology.hl7.org/CodeSystem/observation-category", "code", "laboratory")))));
        resource.put("code", Map.of("text", result.test()));
        resource.put("subject", Map.of("reference", "Patient/" + result.patientId()));
        resource.put("effectiveDateTime", result.collectedOn().toString());
        resource.put("valueQuantity", Map.of("value", result.value(), "unit", result.unit()));
        if (result.low() != null && result.high() != null) {
            resource.put("referenceRange", List.of(Map.of(
                    "low", Map.of("value", result.low(), "unit", result.unit()),
                    "high", Map.of("value", result.high(), "unit", result.unit()))));
        }
        resource.put("derivedFrom", List.of(Map.of("reference", "DocumentReference/" + result.documentId())));
        if (result.extractedAs() != null) {
            resource.put("note", List.of(Map.of("text",
                    "Corrected by a clinician. Extracted as: " + result.extractedAs())));
        }
        return resource;
    }

    private static Map<String, Object> transaction(VerifiedResult result) {
        String observationUrl = "urn:uuid:" + UUID.randomUUID();
        Map<String, Object> provenance = Map.of(
                "resourceType", "Provenance",
                "target", List.of(Map.of("reference", observationUrl)),
                "recorded", Instant.now().truncatedTo(ChronoUnit.SECONDS).toString(),
                "agent", List.of(Map.of("who", Map.of("identifier",
                        Map.of("system", "urn:healthpnexus:user-id", "value", result.clinicianId())))),
                "entity", List.of(Map.of("role", "source",
                        "what", Map.of("reference", "DocumentReference/" + result.documentId()))));
        return Map.of("resourceType", "Bundle", "type", "transaction", "entry", List.of(
                Map.of("fullUrl", observationUrl, "resource", observation(result), "request",
                        Map.of("method", "POST", "url", "Observation",
                                "ifNoneExist", "identifier=" + CASE_SYSTEM + "|" + result.caseId())),
                Map.of("resource", provenance, "request", Map.of("method", "POST", "url", "Provenance"))));
    }
}
