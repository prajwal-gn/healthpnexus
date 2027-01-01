package in.healthpnexus.emr;

import java.math.BigDecimal;
import java.time.LocalDate;

public record Intake(String complaint, BigDecimal temperatureC, Integer pulse, Integer systolic,
                     Integer diastolic, Integer oxygenSaturation, BigDecimal weightKg, String allergies,
                     BigDecimal waistCm, LocalDate waistMeasuredOn, String waistTapeSite,
                     BigDecimal previousWaistCm, Missing waistCmMissing, Missing waistTapeSiteMissing,
                     Missing previousWaistCmMissing) {

    /** Why an answer is absent. No value and no reason means the question was not recorded. */
    public enum Missing { UNKNOWN, DECLINED, UNAVAILABLE }
}
