package in.healthpnexus.orders;

import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

/** Asks the Access service for a consent decision, using the clinician's own token. */
@Component
public class AccessClient {
    private final RestClient access;

    AccessClient(@Value("${access.base-url:http://localhost:8090}") String baseUrl) {
        this.access = RestClient.builder().baseUrl(baseUrl).build();
    }

    public boolean mayReadRecord(String clinicianToken, String patientUserId) {
        try {
            Map<String, Object> answer = access.post().uri("/api/access/check")
                    .headers(headers -> headers.setBearerAuth(clinicianToken))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("patientId", patientUserId, "purpose", "TREATMENT", "scope", "EVERYTHING"))
                    .retrieve()
                    .body(new ParameterizedTypeReference<Map<String, Object>>() { });
            return answer != null && Boolean.TRUE.equals(answer.get("allowed"));
        } catch (RestClientException e) {
            // Nothing is returned to the caller when consent cannot be checked.
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Consent check failed", e);
        }
    }
}
