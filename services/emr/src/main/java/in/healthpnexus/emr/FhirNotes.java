package in.healthpnexus.emr;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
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

/**
 * Visit notes in FHIR. An intake is a QuestionnaireResponse. An assessment is a ClinicalImpression,
 * and an addendum is another ClinicalImpression that points to it through "previous".
 */
@Component
public class FhirNotes {
    private static final String INTAKE_SYSTEM = "urn:healthpnexus:intake";
    private static final String USER_SYSTEM = "urn:healthpnexus:user-id";
    private static final MediaType FHIR_JSON = MediaType.parseMediaType("application/fhir+json");
    private static final ParameterizedTypeReference<Map<String, Object>> JSON =
            new ParameterizedTypeReference<>() { };

    private final RestClient fhir;

    FhirNotes(@Value("${fhir.base-url}") String baseUrl) {
        this.fhir = RestClient.builder().baseUrl(baseUrl)
                .defaultHeader("X-FHIR-Key", System.getenv().getOrDefault("FHIR_API_KEY", "")).defaultHeader("Cache-Control", "no-cache").build();
    }

    public boolean isVisitOf(String patientId, String encounterId) {
        return read("/Encounter/{id}", encounterId).map(e -> refersTo(e, patientId)).orElse(false);
    }

    public boolean isAssessmentOf(String patientId, String assessmentId) {
        return assessment(assessmentId)
                .map(a -> refersTo(a, patientId) && !a.containsKey("previous")).orElse(false);
    }

    /** The visit that an assessment belongs to. */
    public String visitOf(String assessmentId) {
        Map<?, ?> encounter = (Map<?, ?>) assessment(assessmentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND)).get("encounter");
        return String.valueOf(encounter.get("reference")).replace("Encounter/", "");
    }

    /** Empty if this visit already has an intake. */
    public Optional<String> saveIntake(String patientId, String encounterId, String author, Intake intake) {
        try {
            var response = fhir.post().uri("/QuestionnaireResponse")
                    .contentType(FHIR_JSON)
                    .header("Prefer", "return=representation")
                    .header("If-None-Exist", "identifier=" + INTAKE_SYSTEM + "|" + encounterId)
                    .body(intakeResource(patientId, encounterId, author, intake))
                    .retrieve().toEntity(JSON);
            return response.getStatusCode().value() == HttpStatus.CREATED.value()
                    ? Optional.of((String) response.getBody().get("id"))
                    : Optional.empty();
        } catch (RestClientException e) {
            throw unavailable(e);
        }
    }

    public boolean isFinished(String encounterId) {
        return read("/Encounter/{id}", encounterId).map(e -> "finished".equals(e.get("status"))).orElse(false);
    }

    /** Does nothing if the visit is already finished. Fails if the visit changed since it was read. */
    public void finishVisit(String encounterId) {
        Map<String, Object> visit = read("/Encounter/{id}", encounterId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if ("finished".equals(visit.get("status"))) {
            return;
        }
        Map<String, Object> period = new LinkedHashMap<>();
        if (visit.get("period") instanceof Map<?, ?> existing) {
            existing.forEach((key, value) -> period.put((String) key, value));
        }
        period.put("end", now());
        Map<String, Object> finished = new LinkedHashMap<>(visit);
        finished.put("status", "finished");
        finished.put("period", period);
        String version = (String) ((Map<?, ?>) visit.get("meta")).get("versionId");
        try {
            fhir.put().uri("/Encounter/{id}", encounterId)
                    .contentType(FHIR_JSON)
                    .header("If-Match", "W/\"" + version + "\"")
                    .body(finished)
                    .retrieve().toBodilessEntity();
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

    /** The intake as first saved, without its addenda. */
    public Optional<Map<String, Object>> originalIntake(String encounterId) {
        return search("/QuestionnaireResponse?encounter={visit}", "Encounter/" + encounterId).stream()
                .findFirst().map(FhirNotes::toIntake);
    }

    public Optional<String> intakeId(String encounterId) {
        return search("/QuestionnaireResponse?encounter={visit}", "Encounter/" + encounterId).stream()
                .findFirst().map(intake -> (String) intake.get("id"));
    }

    /**
     * A correction to an intake. It is a Communication, not a second QuestionnaireResponse,
     * so that nothing reads it as a new intake.
     */
    public String saveIntakeAddendum(String patientId, String encounterId, String intakeId, String author,
                                     String text) {
        Map<String, Object> resource = Map.of("resourceType", "Communication", "status", "completed",
                "subject", Map.of("reference", "Patient/" + patientId),
                "encounter", Map.of("reference", "Encounter/" + encounterId),
                "about", List.of(Map.of("reference", "QuestionnaireResponse/" + intakeId)),
                "sent", now(), "sender", user(author),
                "payload", List.of(Map.of("contentString", text)));
        try {
            return Idempotency.create(fhir, "Communication", resource);
        } catch (RestClientException e) {
            throw unavailable(e);
        }
    }

    /** previousId is null for an assessment, and the assessment's id for an addendum. */
    public String saveAssessment(String patientId, String encounterId, String author, String text,
                                 String plan, String previousId) {
        Map<String, Object> resource = new LinkedHashMap<>();
        resource.put("resourceType", "ClinicalImpression");
        resource.put("status", "completed");
        resource.put("subject", Map.of("reference", "Patient/" + patientId));
        resource.put("encounter", Map.of("reference", "Encounter/" + encounterId));
        resource.put("date", now());
        resource.put("assessor", user(author));
        resource.put("summary", text);
        if (!plan.isEmpty()) {
            resource.put("note", List.of(Map.of("text", plan)));
        }
        if (previousId != null) {
            resource.put("previous", Map.of("reference", "ClinicalImpression/" + previousId));
        }
        try {
            return Idempotency.create(fhir, "ClinicalImpression", resource);
        } catch (RestClientException e) {
            throw unavailable(e);
        }
    }

    /** The intake (or null) and the assessments of one visit, each with its addenda. */
    public Map<String, Object> notes(String encounterId) {
        String visit = "Encounter/" + encounterId;
        List<Map<?, ?>> intakes = search("/QuestionnaireResponse?encounter={visit}", visit);
        List<Map<?, ?>> impressions = search("/ClinicalImpression?encounter={visit}&_sort=date&_count=100", visit);
        Map<String, Object> notes = new LinkedHashMap<>();
        Map<String, Object> intake = null;
        if (!intakes.isEmpty()) {
            intake = toIntake(intakes.get(0));
            intake.put("addenda", toIntakeAddenda(
                    search("/Communication?encounter={visit}&_sort=sent&_count=100", visit)));
        }
        notes.put("intake", intake);
        notes.put("assessments", toAssessments(impressions));
        return notes;
    }

    static Map<String, Object> intakeResource(String patientId, String encounterId, String author, Intake intake) {
        List<Map<String, Object>> items = new ArrayList<>();
        item(items, "complaint", "valueString", intake.complaint());
        item(items, "temperatureC", "valueDecimal", intake.temperatureC());
        item(items, "pulse", "valueInteger", intake.pulse());
        item(items, "systolic", "valueInteger", intake.systolic());
        item(items, "diastolic", "valueInteger", intake.diastolic());
        item(items, "oxygenSaturation", "valueInteger", intake.oxygenSaturation());
        item(items, "weightKg", "valueDecimal", intake.weightKg());
        item(items, "allergies", "valueString", intake.allergies());
        item(items, "waistCm", "valueDecimal", intake.waistCm());
        item(items, "waistMeasuredOn", "valueDate", asText(intake.waistMeasuredOn()));
        item(items, "waistTapeSite", "valueString", intake.waistTapeSite());
        item(items, "previousWaistCm", "valueDecimal", intake.previousWaistCm());
        item(items, "waistCmMissing", "valueString", asText(intake.waistCmMissing()));
        item(items, "waistTapeSiteMissing", "valueString", asText(intake.waistTapeSiteMissing()));
        item(items, "previousWaistCmMissing", "valueString", asText(intake.previousWaistCmMissing()));
        return Map.of("resourceType", "QuestionnaireResponse", "status", "completed",
                "identifier", Map.of("system", INTAKE_SYSTEM, "value", encounterId),
                "subject", Map.of("reference", "Patient/" + patientId),
                "encounter", Map.of("reference", "Encounter/" + encounterId),
                "authored", now(), "author", user(author), "item", items);
    }

    static Map<String, Object> toIntake(Map<?, ?> resource) {
        Map<String, Object> intake = new LinkedHashMap<>();
        for (Object entry : (List<?>) resource.get("item")) {
            Map<?, ?> item = (Map<?, ?>) entry;
            Map<?, ?> answer = (Map<?, ?>) ((List<?>) item.get("answer")).get(0);
            intake.put((String) item.get("linkId"), answer.values().iterator().next());
        }
        intake.put("recordedBy", userId(resource.get("author")));
        intake.put("recordedAt", resource.get("authored"));
        return intake;
    }

    static List<Map<String, Object>> toIntakeAddenda(List<Map<?, ?>> communications) {
        return communications.stream().map(c -> {
            Map<String, Object> addendum = new LinkedHashMap<>();
            addendum.put("id", c.get("id"));
            addendum.put("text", ((Map<?, ?>) ((List<?>) c.get("payload")).get(0)).get("contentString"));
            addendum.put("author", userId(c.get("sender")));
            addendum.put("createdAt", c.get("sent"));
            return addendum;
        }).toList();
    }

    static List<Map<String, Object>> toAssessments(List<Map<?, ?>> impressions) {
        return impressions.stream().filter(i -> !i.containsKey("previous")).map(assessment -> {
            String reference = "ClinicalImpression/" + assessment.get("id");
            Map<String, Object> result = entry(assessment, "notes");
            result.put("plan", assessment.get("note") instanceof List<?> notes
                    ? ((Map<?, ?>) notes.get(0)).get("text") : "");
            result.put("addenda", impressions.stream()
                    .filter(i -> i.get("previous") instanceof Map<?, ?> previous
                            && reference.equals(previous.get("reference")))
                    .map(addendum -> entry(addendum, "text"))
                    .toList());
            return result;
        }).toList();
    }

    private static Map<String, Object> entry(Map<?, ?> impression, String textName) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("id", impression.get("id"));
        entry.put(textName, impression.get("summary"));
        entry.put("author", userId(impression.get("assessor")));
        entry.put("createdAt", impression.get("date"));
        return entry;
    }

    private static String asText(Object value) {
        return value == null ? null : value.toString();
    }

    private static void item(List<Map<String, Object>> items, String linkId, String type, Object value) {
        if (value != null && !"".equals(value)) {
            items.add(Map.of("linkId", linkId, "answer", List.of(Map.of(type, value))));
        }
    }

    private static Map<String, Object> user(String userId) {
        return Map.of("identifier", Map.of("system", USER_SYSTEM, "value", userId));
    }

    private static String userId(Object reference) {
        return reference instanceof Map<?, ?> map && map.get("identifier") instanceof Map<?, ?> identifier
                ? Objects.toString(identifier.get("value"), "") : "";
    }

    private static String now() {
        return Instant.now().truncatedTo(ChronoUnit.SECONDS).toString();
    }

    private static boolean refersTo(Map<String, Object> resource, String patientId) {
        return resource.get("subject") instanceof Map<?, ?> subject
                && ("Patient/" + patientId).equals(subject.get("reference"));
    }

    private Optional<Map<String, Object>> assessment(String id) {
        return read("/ClinicalImpression/{id}", id);
    }

    private List<Map<?, ?>> search(String path, String visit) {
        try {
            Map<String, Object> bundle = fhir.get().uri(path, visit).retrieve().body(JSON);
            List<Map<?, ?>> found = new ArrayList<>();
            if (bundle.get("entry") instanceof List<?> entries) {
                entries.forEach(e -> found.add((Map<?, ?>) ((Map<?, ?>) e).get("resource")));
            }
            return found;
        } catch (RestClientException e) {
            throw unavailable(e);
        }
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
