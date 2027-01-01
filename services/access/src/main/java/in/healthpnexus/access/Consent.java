package in.healthpnexus.access;

import java.time.OffsetDateTime;
import java.util.UUID;

public record Consent(UUID id, String patientId, String granteeId, Purpose purpose, DataScope scope,
                      OffsetDateTime expiresAt, OffsetDateTime withdrawnAt) {
}
