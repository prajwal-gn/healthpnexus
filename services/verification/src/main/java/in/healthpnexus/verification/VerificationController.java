package in.healthpnexus.verification;

import java.time.LocalDate;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping({
        "/api/patients/{patientId}/verification-cases",
        "/api/v1/patients/{patientId}/verification-cases"
})
public class VerificationController {
    private final VerificationService service;

    public VerificationController(VerificationService service) {
        this.service = service;
    }

    @GetMapping
    public List<VerificationCase> list(@PathVariable String patientId, @AuthenticationPrincipal Jwt jwt) {
        return service.listForPatient(check(patientId), bearer(jwt));
    }

    @GetMapping("/{id}")
    public VerificationCase get(@PathVariable String patientId, @PathVariable Long id,
                                @AuthenticationPrincipal Jwt jwt) {
        return service.getCaseForPatient(check(patientId), id, bearer(jwt));
    }

    @GetMapping("/{id}/history")
    public List<VerificationEvent> history(@PathVariable String patientId, @PathVariable Long id,
                                           @AuthenticationPrincipal Jwt jwt) {
        service.getCaseForPatient(check(patientId), id, bearer(jwt));
        return service.getHistory(id);
    }

    @PostMapping("/{id}/approve")
    public VerificationCase approve(@PathVariable String patientId, @PathVariable Long id,
                                    @RequestBody ApprovalRequest request, @AuthenticationPrincipal Jwt jwt) {
        VerificationCase decided = service.approve(check(patientId), id, jwt.getSubject(), bearer(jwt),
                request.patientMatches(), request.collectedOn(), request.reason(),
                request.reviewedValue(), request.reviewedUnit());
        service.tellDraftFacts(decided, bearer(jwt));
        return decided;
    }

    @PostMapping("/{id}/reject")
    public VerificationCase reject(@PathVariable String patientId, @PathVariable Long id,
                                   @RequestBody DecisionRequest request, @AuthenticationPrincipal Jwt jwt) {
        VerificationCase decided = service.reject(check(patientId), id, jwt.getSubject(), bearer(jwt),
                request.reason());
        service.tellDraftFacts(decided, bearer(jwt));
        return decided;
    }

    @PostMapping("/{id}/correct")
    public VerificationCase correct(@PathVariable String patientId, @PathVariable Long id,
                                    @RequestBody CorrectionRequest request, @AuthenticationPrincipal Jwt jwt) {
        return service.correct(check(patientId), id, request.correctedValue(), request.correctedUnit(),
                jwt.getSubject(), bearer(jwt), request.reason());
    }

    private static String check(String patientId) {
        if (!patientId.matches("[A-Za-z0-9-]{1,64}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return patientId;
    }

    private static String bearer(Jwt jwt) {
        return "Bearer " + jwt.getTokenValue();
    }

    public record ApprovalRequest(boolean patientMatches, LocalDate collectedOn, String reason,
                                  String reviewedValue, String reviewedUnit) {
    }

    public record DecisionRequest(String reason) {
    }

    public record CorrectionRequest(String correctedValue, String correctedUnit, String reason) {
    }
}
