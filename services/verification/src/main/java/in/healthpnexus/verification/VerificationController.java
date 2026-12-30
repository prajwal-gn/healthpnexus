package in.healthpnexus.verification;

import java.util.List;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/patients/{patientId}/verification-cases")
public class VerificationController {

    private final VerificationService verificationService;

    public VerificationController(
            VerificationService verificationService) {
        this.verificationService = verificationService;
    }

    @GetMapping
    public List<VerificationCase> list(
            @PathVariable String patientId,
            @AuthenticationPrincipal Jwt jwt) {

        return verificationService.listForPatient(
                patientId,
                bearerToken(jwt)
        );
    }

    @GetMapping("/{id}")
    public VerificationCase get(
            @PathVariable String patientId,
            @PathVariable Long id,
            @AuthenticationPrincipal Jwt jwt) {

        return verificationService.getCaseForPatient(
                patientId,
                id,
                bearerToken(jwt)
        );
    }

    @GetMapping("/{id}/history")
    public List<VerificationEvent> history(
            @PathVariable String patientId,
            @PathVariable Long id,
            @AuthenticationPrincipal Jwt jwt) {

        verificationService.getCaseForPatient(
                patientId, id, bearerToken(jwt)
        );

        return verificationService.getHistory(id);
    }

    @PostMapping("/{id}/approve")
    public VerificationCase approve(
            @PathVariable String patientId,
            @PathVariable Long id,
            @RequestBody DecisionRequest request,
            @AuthenticationPrincipal Jwt jwt) {

        verificationService.getCaseForPatient(
                patientId, id, bearerToken(jwt)
        );

        return verificationService.approve(
                id, jwt.getSubject(), request.reason()
        );
    }

    @PostMapping("/{id}/reject")
    public VerificationCase reject(
            @PathVariable String patientId,
            @PathVariable Long id,
            @RequestBody DecisionRequest request,
            @AuthenticationPrincipal Jwt jwt) {

        verificationService.getCaseForPatient(
                patientId, id, bearerToken(jwt)
        );

        return verificationService.reject(
                id, jwt.getSubject(), request.reason()
        );
    }

    @PostMapping("/{id}/correct")
    public VerificationCase correct(
            @PathVariable String patientId,
            @PathVariable Long id,
            @RequestBody CorrectionRequest request,
            @AuthenticationPrincipal Jwt jwt) {

        verificationService.getCaseForPatient(
                patientId, id, bearerToken(jwt)
        );

        return verificationService.correct(
                id,
                request.correctedValue(),
                request.correctedUnit(),
                jwt.getSubject(),
                request.reason()
        );
    }

    private String bearerToken(Jwt jwt) {
        return "Bearer " + jwt.getTokenValue();
    }

    public record DecisionRequest(String reason) {}

    public record CorrectionRequest(
            String correctedValue,
            String correctedUnit,
            String reason) {}
}
