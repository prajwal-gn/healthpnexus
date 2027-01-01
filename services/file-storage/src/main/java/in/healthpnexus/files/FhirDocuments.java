package in.healthpnexus.files;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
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

/** The FHIR record that links a stored file to its patient. */
@Component
public class FhirDocuments {
    private static final ParameterizedTypeReference<Map<String, Object>> JSON =
            new ParameterizedTypeReference<>() { };
    private static final MediaType FHIR_JSON = MediaType.parseMediaType("application/fhir+json");

    private final RestClient fhir;

    FhirDocuments(@Value("${fhir.base-url}") String baseUrl) {
        this.fhir = RestClient.builder().baseUrl(baseUrl)
                .defaultHeader("X-FHIR-Key", System.getenv().getOrDefault("FHIR_API_KEY", "")).defaultHeader("Cache-Control", "no-cache").build();
    }

    public boolean patientExists(String patientId) {
        return patient(patientId).isPresent();
    }

    public Optional<Map<String, Object>> patient(String id) {
        return read("/Patient/{id}", id);
    }

    public Optional<Map<String, Object>> document(String id) {
        return read("/DocumentReference/{id}", id);
    }

    /** The document an earlier try with this key created, if there is one. */
    Optional<String> earlier(RetryKey retry) {
        Map<String, Object> bundle;
        try {
            bundle = fhir.get()
                    .uri("/DocumentReference?identifier={token}", RetryKey.KEY_SYSTEM + "|" + retry.token())
                    .retrieve().body(JSON);
        } catch (RestClientException e) {
            throw unavailable(e);
        }
        if (!(bundle.get("entry") instanceof List<?> entries) || entries.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> first = asMap(((Map<?, ?>) entries.get(0)).get("resource"));
        boolean same = ((List<?>) first.get("identifier")).stream()
                .anyMatch(i -> i instanceof Map<?, ?> identifier
                        && RetryKey.HASH_SYSTEM.equals(identifier.get("system"))
                        && retry.hash().equals(identifier.get("value")));
        if (!same) {
            throw new ResponseStatusException(HttpStatus.valueOf(422), "This key was used for a different request");
        }
        return Optional.of((String) first.get("id"));
    }

    /** The 50 most recent documents. */
    public List<Map<String, Object>> list(String patientId) {
        try {
            Map<String, Object> bundle = fhir.get()
                    .uri("/DocumentReference?subject={subject}&_sort=-date&_count=50", "Patient/" + patientId)
                    .retrieve().body(JSON);
            if (!(bundle.get("entry") instanceof List<?> entries)) {
                return List.of();
            }
            return entries.stream().map(e -> asMap(((Map<?, ?>) e).get("resource"))).toList();
        } catch (RestClientException e) {
            throw unavailable(e);
        }
    }

    public String create(String patientId, String authorId, String title, String key,
                         String contentType, byte[] content) {
        RetryKey retry = RetryKey.current();
        try {
            var saved = fhir.post().uri("/DocumentReference")
                    .contentType(FHIR_JSON)
                    .header("Prefer", "return=representation")
                    .headers(headers -> {
                        if (retry != null) {
                            headers.add("If-None-Exist", retry.query());
                        }
                    })
                    .body(resource(patientId, authorId, title, key, contentType, content))
                    .retrieve().toEntity(JSON);
            // 200 means the same upload was saved while this one was running.
            if (retry != null && saved.getStatusCode().value() != HttpStatus.CREATED.value()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "The first request is still in progress");
            }
            return (String) saved.getBody().get("id");
        } catch (RestClientException e) {
            throw unavailable(e);
        }
    }

    /** Saves the new version and marks the old one superseded, both or neither. */
    public String replace(Map<String, Object> old, String patientId, String authorId, String title,
                          String key, String contentType, byte[] content) {
        String oldRef = "DocumentReference/" + old.get("id");
        Map<String, Object> next = resource(patientId, authorId, title, key, contentType, content);
        next.put("relatesTo", List.of(Map.of("code", "replaces", "target", Map.of("reference", oldRef))));

        Map<String, Object> superseded = new LinkedHashMap<>(old);
        superseded.put("status", "superseded");
        String version = (String) asMap(old.get("meta")).get("versionId");

        Map<String, Object> bundle = Map.of("resourceType", "Bundle", "type", "transaction", "entry", List.of(
                Map.of("resource", next, "request", Map.of("method", "POST", "url", "DocumentReference")),
                Map.of("resource", superseded, "request",
                        Map.of("method", "PUT", "url", oldRef, "ifMatch", "W/\"" + version + "\""))));
        try {
            Map<String, Object> result = fhir.post().uri("")
                    .contentType(FHIR_JSON).body(bundle).retrieve().body(JSON);
            Map<?, ?> first = (Map<?, ?>) ((List<?>) result.get("entry")).get(0);
            String location = (String) ((Map<?, ?>) first.get("response")).get("location");
            return location.split("/")[1];
        } catch (HttpClientErrorException e) {
            int status = e.getStatusCode().value();
            if (status == HttpStatus.CONFLICT.value() || status == HttpStatus.PRECONDITION_FAILED.value()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT);
            }
            throw unavailable(e);
        } catch (RestClientException e) {
            throw unavailable(e);
        }
    }

    /** FHIR defines the attachment hash as SHA-1; it detects damage, not tampering. */
    static String sha1(byte[] content) {
        try {
            return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> asMap(Object value) {
        return (Map<String, Object>) value;
    }

    private Optional<Map<String, Object>> read(String path, String id) {
        try {
            return Optional.of(fhir.get().uri(path, id).retrieve().body(JSON));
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

    private static Map<String, Object> resource(String patientId, String authorId, String title, String key,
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
        RetryKey retry = RetryKey.current();
        if (retry != null) {
            resource.put("identifier", retry.identifiers());
        }
        return resource;
    }

    private static ResponseStatusException unavailable(Exception cause) {
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY, "FHIR server request failed", cause);
    }
}
