package in.healthpnexus.access;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class ConsentController {
    record GrantRequest(String granteeId, Purpose purpose, DataScope scope, Integer validDays) {
    }

    record CheckRequest(String patientId, Purpose purpose, DataScope scope) {
    }

    private final ConsentService consents;
    private final RetryKeys retries;

    ConsentController(ConsentService consents, RetryKeys retries) {
        this.consents = consents;
        this.retries = retries;
    }

    @PostMapping("/api/consents")
    @ResponseStatus(HttpStatus.CREATED)
    Consent grant(Authentication auth, @RequestBody GrantRequest request,
                  HttpServletRequest http, HttpServletResponse response) {
        if (!validId(request.granteeId()) || request.purpose() == null || request.scope() == null
                || request.validDays() == null || request.validDays() < 1 || request.validDays() > 365) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        UUID id = retries.once(http, response, auth.getName(), request, () -> consents.grant(auth.getName(),
                request.granteeId(), request.purpose(), request.scope(), request.validDays()).id());
        return consents.listFor(auth.getName()).stream().filter(consent -> consent.id().equals(id)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @GetMapping("/api/consents")
    List<Consent> mine(Authentication auth) {
        return consents.listFor(auth.getName());
    }

    @PostMapping("/api/consents/{id}/withdraw")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void withdraw(Authentication auth, @PathVariable UUID id) {
        if (!consents.withdraw(auth.getName(), id)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    @PostMapping("/api/access/check")
    Map<String, Boolean> check(Authentication auth, @RequestBody CheckRequest request) {
        if (!validId(request.patientId()) || request.purpose() == null || request.scope() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return Map.of("allowed",
                consents.check(auth.getName(), request.patientId(), request.purpose(), request.scope()));
    }

    private static boolean validId(String id) {
        return id != null && !id.isBlank() && id.length() <= 64;
    }
}
