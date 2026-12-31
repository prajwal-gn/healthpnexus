package in.healthpnexus.emr;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

@Component
public class FhirEncounters {
    private final RestClient fhir;

    FhirEncounters(@Value("${fhir.base-url}") String baseUrl) {
        this.fhir = RestClient.builder().baseUrl(baseUrl)
                .defaultHeader("X-FHIR-Key", System.getenv().getOrDefault("FHIR_API_KEY", "")).build();
    }

    /** Returns the new encounter id, or empty if the patient does not exist. */
    public Optional<String> create(String patientId, String clinicianId, NewEncounter encounter) {
        try {
            if (!patientExists(patientId)) {
                return Optional.empty();
            }
            Map<String, Object> saved = fhir.post().uri("/Encounter")
                    .contentType(MediaType.parseMediaType("application/fhir+json"))
                    .header("Prefer", "return=representation")
                    .body(toFhir(patientId, clinicianId, encounter))
                    .retrieve()
                    .body(new ParameterizedTypeReference<Map<String, Object>>() { });
            return Optional.of((String) saved.get("id"));
        } catch (RestClientException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "FHIR server request failed", e);
        }
    }

    private boolean patientExists(String patientId) {
        try {
            fhir.get().uri("/Patient/{id}", patientId).retrieve().toBodilessEntity();
            return true;
        } catch (HttpClientErrorException e) {
            int status = e.getStatusCode().value();
            if (status == HttpStatus.NOT_FOUND.value() || status == HttpStatus.GONE.value()) {
                return false;
            }
            throw e;
        }
    }

    static Map<String, Object> toFhir(String patientId, String clinicianId, NewEncounter encounter) {
        Map<String, Object> resource = new LinkedHashMap<>();
        resource.put("resourceType", "Encounter");
        resource.put("status", "in-progress");
        resource.put("class", Map.of(
                "system", "http://terminology.hl7.org/CodeSystem/v3-ActCode",
                "code", encounter.type().code));
        resource.put("subject", Map.of("reference", "Patient/" + patientId));
        resource.put("participant", List.of(Map.of("individual", Map.of("identifier",
                Map.of("system", "urn:healthpnexus:user-id", "value", clinicianId)))));
        resource.put("period", Map.of("start", encounter.start().toString()));
        resource.put("reasonCode", List.of(Map.of("text", encounter.reason())));
        return resource;
    }
}
