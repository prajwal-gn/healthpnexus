package in.healthpnexus.verification;

import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class DocumentsClient {
    private final RestClient client;

    public DocumentsClient(@Value("${file-storage.base-url}") String baseUrl) {
        this.client = Remote.client(baseUrl);
    }

    public boolean isCurrent(String patientId, String documentId, String bearerToken) {
        List<Map<String, Object>> documents = Remote.call(() -> client.get()
                .uri("/api/patients/{patientId}/documents", patientId)
                .header(HttpHeaders.AUTHORIZATION, bearerToken)
                .retrieve()
                .body(new ParameterizedTypeReference<List<Map<String, Object>>>() { }));
        return documents.stream()
                .anyMatch(d -> documentId.equals(d.get("id")) && "current".equals(d.get("status")));
    }
}
