package in.healthpnexus.emr;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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

/** Stores patients in the FHIR server, which is the only copy of clinical data. */
@Component
public class FhirPatients {
    static final String ABHA_SYSTEM = "https://healthid.ndhm.gov.in";

    private final RestClient fhir;

    FhirPatients(@Value("${fhir.base-url}") String baseUrl) {
        this.fhir = RestClient.builder().baseUrl(baseUrl)
                .defaultHeader("X-FHIR-Key", System.getenv().getOrDefault("FHIR_API_KEY", "")).build();
    }

    /** Returns the new FHIR id, or empty if a patient with this ABHA number already exists. */
    public Optional<String> create(NewPatient patient) {
        Idempotency.Retry retry = Idempotency.retry();
        try {
            if (retry != null) {
                Optional<String> done = Idempotency.earlier(fhir, "Patient", retry);
                if (done.isPresent()) {
                    return done;
                }
            }
            // One condition only: the ABHA number if there is one, otherwise the retry key.
            String condition = patient.abhaNumber() != null ? "identifier=" + ABHA_SYSTEM + "|" + patient.abhaNumber()
                    : retry != null ? retry.query() : null;
            var response = fhir.post().uri("/Patient")
                    .contentType(MediaType.parseMediaType("application/fhir+json"))
                    .header("Prefer", "return=representation")
                    .headers(headers -> {
                        if (condition != null) {
                            headers.add("If-None-Exist", condition);
                        }
                    })
                    .body(withRetry(toFhir(patient), retry))
                    .retrieve()
                    .toEntity(new ParameterizedTypeReference<Map<String, Object>>() { });
            if (response.getStatusCode().value() != HttpStatus.CREATED.value()) {
                return Optional.empty();
            }
            return Optional.of((String) response.getBody().get("id"));
        } catch (HttpClientErrorException e) {
            // 412 means more than one patient already has this ABHA number.
            if (e.getStatusCode().value() == HttpStatus.PRECONDITION_FAILED.value()) {
                return Optional.empty();
            }
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "FHIR server request failed", e);
        } catch (RestClientException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "FHIR server request failed", e);
        }
    }

    /** Patients with this mobile number. Only what is needed to pick the right person. */
    public List<Map<String, String>> findByMobile(String mobile) {
        try {
            Map<String, Object> bundle = fhir.get()
                    .uri("/Patient?phone={mobile}&_count=20", mobile)
                    .header("Cache-Control", "no-cache")
                    .retrieve()
                    .body(new ParameterizedTypeReference<Map<String, Object>>() { });
            return bundle.get("entry") instanceof List<?> entries
                    ? entries.stream().map(e -> summary((Map<?, ?>) ((Map<?, ?>) e).get("resource"))).toList()
                    : List.of();
        } catch (RestClientException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "FHIR server request failed", e);
        }
    }

    private static Map<String, String> summary(Map<?, ?> patient) {
        String name = patient.get("name") instanceof List<?> names && !names.isEmpty()
                && names.get(0) instanceof Map<?, ?> first ? Objects.toString(first.get("text"), "") : "";
        return Map.of("id", Objects.toString(patient.get("id"), ""), "name", name,
                "gender", Objects.toString(patient.get("gender"), ""),
                "birthDate", Objects.toString(patient.get("birthDate"), ""));
    }

    /** Adds the retry key next to any ABHA number. */
    static Map<String, Object> withRetry(Map<String, Object> resource, Idempotency.Retry retry) {
        if (retry == null) {
            return resource;
        }
        List<Object> identifiers = new ArrayList<>();
        if (resource.get("identifier") instanceof List<?> existing) {
            identifiers.addAll(existing);
        }
        identifiers.addAll(retry.identifiers());
        resource.put("identifier", identifiers);
        return resource;
    }

    static Map<String, Object> toFhir(NewPatient patient) {
        Map<String, Object> resource = new LinkedHashMap<>();
        resource.put("resourceType", "Patient");
        resource.put("name", List.of(Map.of("text", patient.name())));
        resource.put("gender", patient.gender().name());
        resource.put("birthDate", patient.birthDate().toString());
        resource.put("telecom", List.of(Map.of("system", "phone", "use", "mobile", "value", patient.mobile())));
        if (patient.abhaNumber() != null) {
            resource.put("identifier", List.of(Map.of("system", ABHA_SYSTEM, "value", patient.abhaNumber())));
        }
        return resource;
    }
}
