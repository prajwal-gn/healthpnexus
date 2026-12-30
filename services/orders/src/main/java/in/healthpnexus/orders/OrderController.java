package in.healthpnexus.orders;

import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class OrderController {
    private static final Logger log = LoggerFactory.getLogger(OrderController.class);

    record NewOrder(String test, String note) {
    }

    record StatusChange(String status, String reason) {
    }

    private final FhirOrders orders;
    private final AccessClient access;

    OrderController(FhirOrders orders, AccessClient access) {
        this.orders = orders;
        this.access = access;
    }

    @PostMapping("/api/patients/{patientId}/orders")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, String> create(JwtAuthenticationToken auth, @PathVariable String patientId,
                               @RequestBody NewOrder request) {
        String test = text(request.test(), 200);
        String note = text(request.note(), 500);
        if (test.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        requireConsent(auth, patientId);
        String id = orders.create(patientId, auth.getName(), test, note);
        log.info("order created id={} patient={} by={}", id, patientId, auth.getName());
        return Map.of("id", id);
    }

    @GetMapping("/api/patients/{patientId}/orders")
    List<Object> list(JwtAuthenticationToken auth, @PathVariable String patientId) {
        requireConsent(auth, patientId);
        return orders.orders(patientId);
    }

    @PostMapping("/api/patients/{patientId}/orders/{orderId}/status")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void changeStatus(JwtAuthenticationToken auth, @PathVariable String patientId, @PathVariable String orderId,
                      @RequestBody StatusChange request) {
        String reason = text(request.reason(), 500);
        boolean completed = "completed".equals(request.status());
        boolean cancelled = "cancelled".equals(request.status());
        // A cancellation needs a reason.
        if (!validId(orderId) || !(completed || cancelled) || (cancelled && reason.isEmpty())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        requireConsent(auth, patientId);
        Map<String, Object> order = orders.order(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        // FHIR calls a cancelled order "revoked".
        orders.save(FhirOrders.changed(order, patientId, completed ? "completed" : "revoked",
                cancelled ? reason : ""));
        log.info("order {} id={} patient={} by={}", request.status(), orderId, patientId, auth.getName());
    }

    /** The signer is taken from the login, never from the request. */
    @PostMapping("/api/patients/{patientId}/orders/{orderId}/sign")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void sign(JwtAuthenticationToken auth, @PathVariable String patientId, @PathVariable String orderId) {
        if (!validId(orderId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        requireConsent(auth, patientId);
        Map<String, Object> order = orders.order(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        // save() refuses a stale copy, so two requests cannot both sign.
        orders.save(FhirOrders.signed(order, patientId, auth.getName()));
        log.info("order signed id={} patient={} by={}", orderId, patientId, auth.getName());
    }

    private void requireConsent(JwtAuthenticationToken auth, String patientId) {
        if (!validId(patientId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        Map<String, Object> patient = orders.patient(patientId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        String userId = linkedUser(patient);
        boolean allowed = userId != null && isAdult(patient.get("birthDate"))
                && access.mayReadRecord(auth.getToken().getTokenValue(), userId);
        log.info("order access patient={} by={} allowed={}", patientId, auth.getName(), allowed);
        if (!allowed) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }

    private static String linkedUser(Map<String, Object> patient) {
        if (patient.get("identifier") instanceof List<?> identifiers) {
            for (Object item : identifiers) {
                if (item instanceof Map<?, ?> identifier
                        && FhirOrders.USER_SYSTEM.equals(identifier.get("system"))) {
                    return (String) identifier.get("value");
                }
            }
        }
        return null;
    }

    /** A missing or incomplete date of birth counts as not adult. */
    private static boolean isAdult(Object birthDate) {
        try {
            LocalDate born = LocalDate.parse(String.valueOf(birthDate));
            return Period.between(born, LocalDate.now(ZoneId.of("Asia/Kolkata"))).getYears() >= 18;
        } catch (DateTimeParseException e) {
            return false;
        }
    }

    private static boolean validId(String id) {
        return id.matches("[A-Za-z0-9-]{1,64}");
    }

    private static String text(String value, int max) {
        String text = value == null ? "" : value.strip();
        if (text.length() > max) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return text;
    }
}
