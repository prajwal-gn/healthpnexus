package in.healthpnexus.emr;

import java.math.BigDecimal;

public record Intake(String complaint, BigDecimal temperatureC, Integer pulse, Integer systolic,
                     Integer diastolic, Integer oxygenSaturation, BigDecimal weightKg, String allergies) {
}
