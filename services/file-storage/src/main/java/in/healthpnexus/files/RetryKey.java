package in.healthpnexus.files;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpStatus;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

/**
 * The Idempotency-Key of one upload. It is stored on the document record, so that sending the same
 * upload again finds the first one.
 */
record RetryKey(String token, String hash) {
    static final String KEY_SYSTEM = "urn:healthpnexus:idempotency";
    static final String HASH_SYSTEM = "urn:healthpnexus:request-hash";
    private static final String ATTRIBUTE = "healthpnexus.retryKey";

    /** Reads the key and remembers it for this request. Null if none was sent on an old /api path. */
    static RetryKey read(HttpServletRequest request, String userId, String title, byte[] content) {
        String key = request.getHeader("Idempotency-Key");
        if (key == null) {
            if (request.getAttribute(RequestFilter.V1) != null) {
                throw new ResponseStatusException(HttpStatus.valueOf(422), "Send an Idempotency-Key header");
            }
            return null;
        }
        if (!key.matches("[A-Za-z0-9-]{8,64}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        String token = sha256((userId + "\n" + request.getRequestURI() + "\n" + key)
                .getBytes(StandardCharsets.UTF_8));
        String hash = sha256((title + "\n" + sha256(content)).getBytes(StandardCharsets.UTF_8));
        RetryKey retry = new RetryKey(token, hash);
        request.setAttribute(ATTRIBUTE, retry);
        return retry;
    }

    static RetryKey current() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                ? (RetryKey) attributes.getRequest().getAttribute(ATTRIBUTE) : null;
    }

    String query() {
        return "identifier=" + KEY_SYSTEM + "|" + token;
    }

    List<Map<String, Object>> identifiers() {
        return List.of(Map.of("system", KEY_SYSTEM, "value", token), Map.of("system", HASH_SYSTEM, "value", hash));
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
