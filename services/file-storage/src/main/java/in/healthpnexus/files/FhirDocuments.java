package in.healthpnexus.files;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

/** The FHIR record that links a stored file to its patient. */
@Component
public class FhirDocuments {
    private final RestClient fhir;

    FhirDocuments(@Value("${fhir.base-url}") String baseUrl) {
        this.fhir = RestClient.builder().baseUrl(baseUrl).build();
    }

    public boolean patientExists(String patientId) {
        try {
            fhir.get().uri("/Patient/{id}", patientId).retrieve().toBodilessEntity();
            return true;
        } catch (HttpClientErrorException e) {
            int status = e.getStatusCode().value();
            if (status == HttpStatus.NOT_FOUND.value() || status == HttpStatus.GONE.value()) {
                return false;
            }
            throw unavailable(e);
        } catch (RestClientException e) {
            throw unavailable(e);
        }
    }

    public String create(String patientId, String authorId, String title, String key,
                         String contentType, byte[] content) {
        Map<String, Object> attachment = new LinkedHashMap<>();
        attachment.put("contentType", contentType);
        attachment.put("url", "urn:healthpnexus:file:" + key);
        attachment.put("size", content.length);
        attachment.put("hash", sha1(content));
        attachment.put("title", title);

        Map<String, Object> resource = new LinkedHashMap<>();
        resource.put("resourceType", "DocumentReference");
        resource.put("status", "current");
        resource.put("subject", Map.of("reference", "Patient/" + patientId));
        resource.put("date", Instant.now().truncatedTo(ChronoUnit.SECONDS).toString());
        resource.put("author", List.of(Map.of("identifier",
                Map.of("system", "urn:healthpnexus:user-id", "value", authorId))));
        resource.put("content", List.of(Map.of("attachment", attachment)));
        try {
            Map<String, Object> saved = fhir.post().uri("/DocumentReference")
                    .contentType(MediaType.parseMediaType("application/fhir+json"))
                    .header("Prefer", "return=representation")
                    .body(resource)
                    .retrieve()
                    .body(new ParameterizedTypeReference<Map<String, Object>>() { });
            return (String) saved.get("id");
        } catch (RestClientException e) {
            throw unavailable(e);
        }
    }

    /** FHIR defines the attachment hash as SHA-1; it detects damage, not tampering. */
    private static String sha1(byte[] content) {
        try {
            return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ResponseStatusException unavailable(Exception cause) {
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY, "FHIR server request failed", cause);
    }
}
