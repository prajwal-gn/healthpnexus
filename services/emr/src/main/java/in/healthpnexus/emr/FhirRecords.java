package in.healthpnexus.emr;

import java.util.ArrayList;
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
public class FhirRecords {
    static final String USER_SYSTEM = "urn:healthpnexus:user-id";
    private static final ParameterizedTypeReference<Map<String, Object>> JSON =
            new ParameterizedTypeReference<>() { };

    private final RestClient fhir;

    FhirRecords(@Value("${fhir.base-url}") String baseUrl) {
        // no-cache stops the FHIR server from answering with an earlier search result.
        this.fhir = RestClient.builder().baseUrl(baseUrl)
                .defaultHeader("X-FHIR-Key", System.getenv().getOrDefault("FHIR_API_KEY", "")).defaultHeader("Cache-Control", "no-cache").build();
    }

    public Optional<Map<String, Object>> patient(String id) {
        try {
            return Optional.of(fhir.get().uri("/Patient/{id}", id).retrieve().body(JSON));
        } catch (HttpClientErrorException e) {
            int status = e.getStatusCode().value();
            if (status == HttpStatus.NOT_FOUND.value() || status == HttpStatus.GONE.value()) {
                return Optional.empty();
            }
            throw unavailable(e);
        } catch (RestClientException e) {
            throw unavailable(e);
        }
    }

    public boolean isUserLinked(String userId) {
        try {
            Map<String, Object> bundle = fhir.get()
                    .uri("/Patient?identifier={token}", USER_SYSTEM + "|" + userId)
                    .retrieve().body(JSON);
            return !entries(bundle).isEmpty();
        } catch (RestClientException e) {
            throw unavailable(e);
        }
    }

    /** Adds the login id to the patient. Fails if the record changed since it was read. */
    public void link(Map<String, Object> patient, String userId) {
        Map<String, Object> updated = new LinkedHashMap<>(patient);
        List<Object> identifiers = new ArrayList<>();
        if (patient.get("identifier") instanceof List<?> existing) {
            identifiers.addAll(existing);
        }
        identifiers.add(Map.of("system", USER_SYSTEM, "value", userId));
        updated.put("identifier", identifiers);
        String version = (String) ((Map<?, ?>) patient.get("meta")).get("versionId");
        try {
            fhir.put().uri("/Patient/{id}", patient.get("id"))
                    .contentType(MediaType.parseMediaType("application/fhir+json"))
                    .header("If-Match", "W/\"" + version + "\"")
                    .body(updated)
                    .retrieve().toBodilessEntity();
        } catch (RestClientException e) {
            throw unavailable(e);
        }
    }

    /** The 50 most recent encounters. */
    public List<Object> encounters(String patientId) {
        try {
            Map<String, Object> bundle = fhir.get()
                    .uri("/Encounter?subject={subject}&_sort=-date&_count=50", "Patient/" + patientId)
                    .retrieve().body(JSON);
            return entries(bundle).stream().<Object>map(e -> ((Map<?, ?>) e).get("resource")).toList();
        } catch (RestClientException e) {
            throw unavailable(e);
        }
    }

    /** The 100 most recent verified results. */
    public List<Object> observations(String patientId) {
        try {
            Map<String, Object> bundle = fhir.get()
                    .uri("/Observation?subject={subject}&_sort=-date&_count=100", "Patient/" + patientId)
                    .retrieve().body(JSON);
            return entries(bundle).stream().<Object>map(e -> ((Map<?, ?>) e).get("resource")).toList();
        } catch (RestClientException e) {
            throw unavailable(e);
        }
    }

    static Optional<String> linkedUser(Map<String, Object> patient) {
        if (patient.get("identifier") instanceof List<?> identifiers) {
            for (Object item : identifiers) {
                if (item instanceof Map<?, ?> identifier && USER_SYSTEM.equals(identifier.get("system"))) {
                    return Optional.ofNullable((String) identifier.get("value"));
                }
            }
        }
        return Optional.empty();
    }

    private static List<?> entries(Map<String, Object> bundle) {
        return bundle.get("entry") instanceof List<?> list ? list : List.of();
    }

    private static ResponseStatusException unavailable(Exception cause) {
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY, "FHIR server request failed", cause);
    }
}
