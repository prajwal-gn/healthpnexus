package in.healthpnexus.orders;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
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

/** Orders are FHIR ServiceRequest resources. This service keeps no database of its own. */
@Component
public class FhirOrders {
    static final String USER_SYSTEM = "urn:healthpnexus:user-id";
    static final String SIGNATURE_URL = "urn:healthpnexus:signature";
    private static final MediaType FHIR_JSON = MediaType.parseMediaType("application/fhir+json");
    private static final ParameterizedTypeReference<Map<String, Object>> JSON =
            new ParameterizedTypeReference<>() { };

    private final RestClient fhir;

    FhirOrders(@Value("${fhir.base-url}") String baseUrl) {
        // no-cache stops the FHIR server from answering with an earlier search result.
        this.fhir = RestClient.builder().baseUrl(baseUrl)
                .defaultHeader("X-FHIR-Key", System.getenv().getOrDefault("FHIR_API_KEY", "")).defaultHeader("Cache-Control", "no-cache").build();
    }

    public Optional<Map<String, Object>> patient(String id) {
        return read("/Patient/{id}", id);
    }

    public Optional<Map<String, Object>> order(String id) {
        return read("/ServiceRequest/{id}", id);
    }

    /** The 100 most recent orders. */
    public List<Object> orders(String patientId) {
        try {
            Map<String, Object> bundle = fhir.get()
                    .uri("/ServiceRequest?subject={subject}&_sort=-authored&_count=100", "Patient/" + patientId)
                    .retrieve().body(JSON);
            return bundle.get("entry") instanceof List<?> entries
                    ? entries.stream().<Object>map(e -> ((Map<?, ?>) e).get("resource")).toList()
                    : List.of();
        } catch (RestClientException e) {
            throw unavailable(e);
        }
    }

    public String create(String patientId, String clinicianId, String test, String note) {
        try {
            Map<String, Object> saved = fhir.post().uri("/ServiceRequest")
                    .contentType(FHIR_JSON)
                    .header("Prefer", "return=representation")
                    .body(toFhir(patientId, clinicianId, test, note))
                    .retrieve().body(JSON);
            return (String) saved.get("id");
        } catch (RestClientException e) {
            throw unavailable(e);
        }
    }

    /** Fails with 409 if the order changed since it was read. */
    public void save(Map<String, Object> order) {
        String version = (String) ((Map<?, ?>) order.get("meta")).get("versionId");
        try {
            fhir.put().uri("/ServiceRequest/{id}", order.get("id"))
                    .contentType(FHIR_JSON)
                    .header("If-Match", "W/\"" + version + "\"")
                    .body(order)
                    .retrieve().toBodilessEntity();
        } catch (HttpClientErrorException e) {
            int status = e.getStatusCode().value();
            if (status == HttpStatus.CONFLICT.value() || status == 412) {
                throw new ResponseStatusException(HttpStatus.CONFLICT);
            }
            throw unavailable(e);
        } catch (RestClientException e) {
            throw unavailable(e);
        }
    }

    static Map<String, Object> toFhir(String patientId, String clinicianId, String test, String note) {
        Map<String, Object> resource = new LinkedHashMap<>();
        resource.put("resourceType", "ServiceRequest");
        resource.put("status", "active");
        resource.put("intent", "order");
        resource.put("category", List.of(Map.of("text", "Laboratory")));
        resource.put("code", Map.of("text", test));
        resource.put("subject", Map.of("reference", "Patient/" + patientId));
        resource.put("authoredOn", OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS).toString());
        resource.put("requester", Map.of("identifier", Map.of("system", USER_SYSTEM, "value", clinicianId)));
        if (!note.isEmpty()) {
            resource.put("note", List.of(Map.of("text", note)));
        }
        return resource;
    }

    /**
     * A copy of the order with its new status. Only an active order of this patient can change.
     * The reason, if any, is added to the notes.
     */
    static Map<String, Object> changed(Map<String, Object> order, String patientId, String fhirStatus,
                                       String reason) {
        if (!(order.get("subject") instanceof Map<?, ?> subject)
                || !("Patient/" + patientId).equals(subject.get("reference"))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        if (!"active".equals(order.get("status"))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        Map<String, Object> updated = new LinkedHashMap<>(order);
        updated.put("status", fhirStatus);
        if (!reason.isEmpty()) {
            List<Object> notes = new ArrayList<>();
            if (order.get("note") instanceof List<?> existing) {
                notes.addAll(existing);
            }
            notes.add(Map.of("text", "Cancelled: " + reason));
            updated.put("note", notes);
        }
        return updated;
    }

    /**
     * A copy of the order marked as signed. Only the clinician who ordered it can sign, and only
     * once, while the order is active. This records who approved it; it is not a cryptographic signature.
     */
    static Map<String, Object> signed(Map<String, Object> order, String patientId, String clinicianId) {
        if (!(order.get("subject") instanceof Map<?, ?> subject)
                || !("Patient/" + patientId).equals(subject.get("reference"))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        if (!(order.get("requester") instanceof Map<?, ?> requester
                && requester.get("identifier") instanceof Map<?, ?> identifier
                && clinicianId.equals(identifier.get("value")))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        List<Object> extensions = new ArrayList<>();
        if (order.get("extension") instanceof List<?> existing) {
            extensions.addAll(existing);
        }
        boolean alreadySigned = extensions.stream()
                .anyMatch(e -> e instanceof Map<?, ?> extension && SIGNATURE_URL.equals(extension.get("url")));
        if (alreadySigned || !"active".equals(order.get("status"))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        extensions.add(Map.of("url", SIGNATURE_URL, "valueSignature", Map.of(
                "type", List.of(Map.of("system", "urn:iso-astm:E1762-95:2013", "code", "1.2.840.10065.1.12.1.1")),
                "when", OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS).toString(),
                "who", Map.of("identifier", Map.of("system", USER_SYSTEM, "value", clinicianId)))));
        Map<String, Object> updated = new LinkedHashMap<>(order);
        updated.put("extension", extensions);
        return updated;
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

    private static ResponseStatusException unavailable(Exception cause) {
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY, "FHIR server request failed", cause);
    }
}
