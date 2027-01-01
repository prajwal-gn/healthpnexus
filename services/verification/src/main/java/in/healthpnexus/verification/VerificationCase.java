

package in.healthpnexus.verification;

import java.time.OffsetDateTime;

public record VerificationCase(
        Long id,
        String patientId,
        Long draftFactId,
        String documentId,
        String originalTest,
        String originalValue,
        String originalUnit,
        String correctedValue,
        String correctedUnit,
        String status,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
