package in.healthpnexus.verification;

import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class DraftFactsClient {
    private final RestClient client;

    public DraftFactsClient(@Value("${draft-facts.base-url}") String baseUrl) {
        this.client = Remote.client(baseUrl);
    }

    public List<DraftFact> getDrafts(String patientId, String bearerToken) {
        return Remote.call(() -> client.get()
                .uri("/api/patients/{patientId}/drafts", patientId)
                .header(HttpHeaders.AUTHORIZATION, bearerToken)
                .retrieve()
                .body(new ParameterizedTypeReference<List<DraftFact>>() { }));
    }

    public void setStatus(String patientId, long draftId, String status, String bearerToken) {
        Remote.call(() -> client.post()
                .uri("/api/patients/{patientId}/drafts/{draftId}/status", patientId, draftId)
                .header(HttpHeaders.AUTHORIZATION, bearerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("status", status))
                .retrieve()
                .toBodilessEntity());
    }
}
