package in.healthpnexus.access;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * Creates a record once per Idempotency-Key. The record and its key are saved together or not at
 * all. Call this only after the caller's permission has been checked.
 */
@Component
public class RetryKeys {
    private record Saved(String hash, UUID recordId) {
    }

    private final JdbcClient db;
    private final TransactionTemplate transaction;

    RetryKeys(JdbcClient db, PlatformTransactionManager transactions) {
        this.db = db;
        this.transaction = new TransactionTemplate(transactions);
    }

    /** Returns the id of the new record, or of the one an earlier try created. */
    UUID once(HttpServletRequest request, HttpServletResponse response, String userId, Object body,
              Supplier<UUID> create) {
        String key = request.getHeader("Idempotency-Key");
        if (key == null) {
            // /api/v1 requires a key; the older paths may leave it out.
            if (request.getAttribute(RequestFilter.V1) != null) {
                throw new ResponseStatusException(HttpStatus.valueOf(422), "Send an Idempotency-Key header");
            }
            return create.get();
        }
        if (!key.matches("[A-Za-z0-9-]{8,64}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        String token = sha256(userId + "\n" + request.getRequestURI() + "\n" + key);
        String hash = sha256(String.valueOf(body));
        Optional<Saved> earlier = db.sql("SELECT body_hash, record_id FROM retry_key WHERE token = ?")
                .params(token)
                .query((rs, row) -> new Saved(rs.getString("body_hash"), rs.getObject("record_id", UUID.class)))
                .optional();
        if (earlier.isPresent()) {
            if (!earlier.get().hash().equals(hash)) {
                throw new ResponseStatusException(HttpStatus.valueOf(422), "This key was used for a different request");
            }
            response.setHeader("Idempotency-Replayed", "true");
            return earlier.get().recordId();
        }
        try {
            return transaction.execute(status -> {
                UUID id = create.get();
                db.sql("INSERT INTO retry_key (token, body_hash, record_id, created_at) VALUES (?, ?, ?, ?)")
                        .params(token, hash, id, OffsetDateTime.now(ZoneOffset.UTC))
                        .update();
                return id;
            });
        } catch (DuplicateKeyException e) {
            // The same request finished while this one was running; this one was undone.
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The first request is still in progress");
        }
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
