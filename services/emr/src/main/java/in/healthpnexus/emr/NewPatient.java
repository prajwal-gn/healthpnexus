package in.healthpnexus.emr;

import java.time.LocalDate;

public record NewPatient(String name, Gender gender, LocalDate birthDate, String mobile, String abhaNumber) {
    public enum Gender {
        male, female, other, unknown
    }
}
