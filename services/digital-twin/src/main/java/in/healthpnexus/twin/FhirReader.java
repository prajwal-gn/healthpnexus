package in.healthpnexus.twin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

/** Read-only access to the FHIR server. This service never writes clinical data. */
@Component
public class FhirReader {
    private static final ParameterizedTypeReference<Map<String, Object>> JSON =
            new ParameterizedTypeReference<>() { };

    /** complete is false when the server has older matches than the ones it returned. */
    public record Found(List<Map<?, ?>> resources, boolean complete) {
    }

    private final RestClient fhir;

    FhirReader(@Value("${fhir.base-url}") String baseUrl) {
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

    /** Newest first, by the given FHIR date field, so that a limit only ever drops old entries. */
    public Found newest(String type, String dateField, String patientId) {
        try {
            Map<String, Object> bundle = fhir.get()
                    .uri("/" + type + "?subject={subject}&_sort=-" + dateField + "&_count=200",
                            "Patient/" + patientId)
                    .retrieve().body(JSON);
            List<Map<?, ?>> resources = new ArrayList<>();
            if (bundle.get("entry") instanceof List<?> entries) {
                entries.forEach(e -> resources.add((Map<?, ?>) ((Map<?, ?>) e).get("resource")));
            }
            boolean more = bundle.get("link") instanceof List<?> links && links.stream()
                    .anyMatch(l -> l instanceof Map<?, ?> link && "next".equals(link.get("relation")));
            return new Found(resources, !more);
        } catch (RestClientException e) {
            throw unavailable(e);
        }
    }

    private static ResponseStatusException unavailable(Exception cause) {
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY, "FHIR server request failed", cause);
    }
}
