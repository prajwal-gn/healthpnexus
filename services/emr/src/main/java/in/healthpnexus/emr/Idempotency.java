package in.healthpnexus.emr;

import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.core.MethodParameter;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;

/**
 * Creates a FHIR resource once per Idempotency-Key. The key, scoped to the user and path, is
 * stored on the resource, so a repeat finds the first one. Only the old /api paths may leave it out.
 * Call this only after the caller's permission has been checked.
 */
@RestControllerAdvice
public class Idempotency extends RequestBodyAdviceAdapter {
    static final String BODY_HASH = "healthpnexus.bodyHash";
    private static final String KEY_SYSTEM = "urn:healthpnexus:idempotency";
    private static final String HASH_SYSTEM = "urn:healthpnexus:request-hash";
    private static final ParameterizedTypeReference<Map<String, Object>> JSON =
            new ParameterizedTypeReference<>() { };

    @Override
    public boolean supports(MethodParameter parameter, Type targetType,
                            Class<? extends HttpMessageConverter<?>> converter) {
        return true;
    }

    /** Remembers what was asked for. Request bodies are records, so toString() covers every field. */
    @Override
    public Object afterBodyRead(Object body, HttpInputMessage message, MethodParameter parameter, Type targetType,
                                Class<? extends HttpMessageConverter<?>> converter) {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            attributes.getRequest().setAttribute(BODY_HASH, sha256(String.valueOf(body)));
        }
        return body;
    }

    /** The key sent with this request, ready to be stored on the resource. */
    record Retry(String token, String hash) {
        String query() {
            return "identifier=" + KEY_SYSTEM + "|" + token;
        }

        List<Map<String, Object>> identifiers() {
            return List.of(Map.of("system", KEY_SYSTEM, "value", token),
                    Map.of("system", HASH_SYSTEM, "value", hash));
        }
    }

    /** Null if no key was sent, which only the old /api paths allow. */
    static Retry retry() {
        ServletRequestAttributes attributes = attributes();
        if (attributes == null) {
            return null;
        }
        HttpServletRequest request = attributes.getRequest();
        String key = request.getHeader("Idempotency-Key");
        if (key == null) {
            // /api/v1 requires a key, so that a repeated request cannot create a second record.
            if (request.getAttribute(RequestFilter.V1) != null) {
                throw new ResponseStatusException(HttpStatus.valueOf(422), "Send an Idempotency-Key header");
            }
            return null;
        }
        if (!key.matches("[A-Za-z0-9-]{8,64}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        String token = sha256(request.getUserPrincipal().getName() + "\n" + request.getRequestURI() + "\n" + key);
        return new Retry(token, String.valueOf(request.getAttribute(BODY_HASH)));
    }

    /** The id of the resource an earlier try with this key created, if there is one. */
    static Optional<String> earlier(RestClient fhir, String type, Retry retry) {
        Map<String, Object> bundle = fhir.get()
                .uri("/{type}?identifier={token}", type, KEY_SYSTEM + "|" + retry.token())
                .header("Cache-Control", "no-cache")
                .retrieve().body(JSON);
        if (!(bundle.get("entry") instanceof List<?> entries) || entries.isEmpty()) {
            return Optional.empty();
        }
        Map<?, ?> first = (Map<?, ?>) ((Map<?, ?>) entries.get(0)).get("resource");
        boolean same = ((List<?>) first.get("identifier")).stream()
                .anyMatch(i -> i instanceof Map<?, ?> identifier && HASH_SYSTEM.equals(identifier.get("system"))
                        && retry.hash().equals(identifier.get("value")));
        if (!same) {
            throw new ResponseStatusException(HttpStatus.valueOf(422), "This key was used for a different request");
        }
        ServletRequestAttributes attributes = attributes();
        if (attributes != null && attributes.getResponse() != null) {
            attributes.getResponse().setHeader("Idempotency-Replayed", "true");
        }
        return Optional.of((String) first.get("id"));
    }

    private static ServletRequestAttributes attributes() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a ? a : null;
    }

    /** Returns the id of the new resource, or of the one an earlier try created. */
    static String create(RestClient fhir, String type, Map<String, Object> resource) {
        Retry retry = retry();
        if (retry == null) {
            return (String) post(fhir, type, resource, null).getBody().get("id");
        }
        Map<String, Object> keyed = new LinkedHashMap<>(resource);
        keyed.put("identifier", retry.identifiers());

        ResponseEntity<Map<String, Object>> response;
        try {
            response = post(fhir, type, keyed, retry.query());
        } catch (HttpClientErrorException e) {
            int status = e.getStatusCode().value();
            if (status == 409 || status == 412) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "The first request is still in progress");
            }
            throw e;
        }
        if (response.getStatusCode().value() == 201) {
            return (String) response.getBody().get("id");
        }

        return earlier(fhir, type, retry).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.CONFLICT, "The first request is still in progress"));
    }

    private static ResponseEntity<Map<String, Object>> post(RestClient fhir, String type,
                                                            Map<String, Object> resource, String ifNoneExist) {
        RestClient.RequestBodySpec request = fhir.post().uri("/" + type)
                .contentType(MediaType.parseMediaType("application/fhir+json"))
                .header("Prefer", "return=representation");
        if (ifNoneExist != null) {
            request.header("If-None-Exist", ifNoneExist);
        }
        return request.body(resource).retrieve().toEntity(JSON);
    }

    static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
