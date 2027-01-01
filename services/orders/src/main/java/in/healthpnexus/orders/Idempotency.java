package in.healthpnexus.orders;

import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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

    /** Returns the id of the new resource, or of the one an earlier try created. */
    static String create(RestClient fhir, String type, Map<String, Object> resource) {
        ServletRequestAttributes attributes =
                RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a ? a : null;
        String key = attributes == null ? null : attributes.getRequest().getHeader("Idempotency-Key");
        if (key == null) {
            // /api/v1 requires a key, so that a repeated request cannot create a second record.
            if (attributes != null && attributes.getRequest().getAttribute(RequestFilter.V1) != null) {
                throw new ResponseStatusException(HttpStatus.valueOf(422), "Send an Idempotency-Key header");
            }
            return (String) post(fhir, type, resource, null).getBody().get("id");
        }
        if (!key.matches("[A-Za-z0-9-]{8,64}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        HttpServletRequest request = attributes.getRequest();
        String token = sha256(request.getUserPrincipal().getName() + "\n" + request.getRequestURI() + "\n" + key);
        String hash = String.valueOf(request.getAttribute(BODY_HASH));
        Map<String, Object> keyed = new LinkedHashMap<>(resource);
        keyed.put("identifier", List.of(Map.of("system", KEY_SYSTEM, "value", token),
                Map.of("system", HASH_SYSTEM, "value", hash)));

        ResponseEntity<Map<String, Object>> response;
        try {
            response = post(fhir, type, keyed, "identifier=" + KEY_SYSTEM + "|" + token);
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

        Map<String, Object> bundle = fhir.get()
                .uri("/{type}?identifier={token}", type, KEY_SYSTEM + "|" + token)
                .header("Cache-Control", "no-cache")
                .retrieve().body(JSON);
        Map<?, ?> first = (Map<?, ?>) ((Map<?, ?>) ((List<?>) bundle.get("entry")).get(0)).get("resource");
        boolean same = ((List<?>) first.get("identifier")).stream()
                .anyMatch(i -> i instanceof Map<?, ?> identifier && HASH_SYSTEM.equals(identifier.get("system"))
                        && hash.equals(identifier.get("value")));
        if (!same) {
            throw new ResponseStatusException(HttpStatus.valueOf(422), "This key was used for a different request");
        }
        if (attributes.getResponse() != null) {
            attributes.getResponse().setHeader("Idempotency-Replayed", "true");
        }
        return (String) first.get("id");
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
