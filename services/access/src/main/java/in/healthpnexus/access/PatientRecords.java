package in.healthpnexus.access;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

/** Finds the FHIR patient record that belongs to a patient's login. */
@Component
public class PatientRecords {
    private final RestClient fhir;

    PatientRecords(@Value("${fhir.base-url:http://localhost:8082/fhir}") String baseUrl) {
        this.fhir = RestClient.builder().baseUrl(baseUrl).defaultHeader("Cache-Control", "no-cache").build();
    }

    public Optional<String> recordId(String userId) {
        try {
            Map<String, Object> bundle = fhir.get()
                    .uri("/Patient?identifier={token}", "urn:healthpnexus:user-id|" + userId)
                    .retrieve()
                    .body(new ParameterizedTypeReference<Map<String, Object>>() { });
            if (bundle.get("entry") instanceof List<?> entries && entries.size() == 1) {
                Map<?, ?> patient = (Map<?, ?>) ((Map<?, ?>) entries.get(0)).get("resource");
                return Optional.of((String) patient.get("id"));
            }
            return Optional.empty();
        } catch (RestClientException e) {
            // Nobody is let in when the record cannot be checked.
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Patient lookup failed", e);
        }
    }
}
