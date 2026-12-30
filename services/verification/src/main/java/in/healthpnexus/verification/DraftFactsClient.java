

package in.healthpnexus.verification;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class DraftFactsClient {

    private final RestClient restClient;

    public DraftFactsClient(
            @Value("${draft-facts.base-url}") String baseUrl) {

        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .build();
    }

    public List<DraftFact> getDrafts(
            String patientId,
            String bearerToken) {

        return restClient.get()
                .uri("/api/patients/{patientId}/drafts", patientId)
                .header(HttpHeaders.AUTHORIZATION, bearerToken)
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(new ParameterizedTypeReference<List<DraftFact>>() {});
    }
}
