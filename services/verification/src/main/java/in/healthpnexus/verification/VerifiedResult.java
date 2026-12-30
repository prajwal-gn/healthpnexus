package in.healthpnexus.verification;

import java.math.BigDecimal;
import java.time.LocalDate;

/** A result a clinician has approved. The extracted fields are kept when corrected. */
public record VerifiedResult(long caseId, String patientId, String documentId, String test,
                             BigDecimal value, String unit, BigDecimal low, BigDecimal high,
                             LocalDate collectedOn, String clinicianId, String extractedAs) {
}
