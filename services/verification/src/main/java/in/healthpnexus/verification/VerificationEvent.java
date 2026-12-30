

package in.healthpnexus.verification;

import java.time.OffsetDateTime;

public record VerificationEvent(
        Long id,
        Long verificationId,
        String action,
        String clinicianId,
        String reason,
        String previousValue,
        String newValue,
        OffsetDateTime createdAt
) {
}
