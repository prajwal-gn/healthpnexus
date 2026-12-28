package in.healthpnexus.emr;

import java.time.OffsetDateTime;

public record NewEncounter(Type type, OffsetDateTime start, String reason) {
    public enum Type {
        outpatient("AMB"), emergency("EMER"), inpatient("IMP");

        final String code;

        Type(String code) {
            this.code = code;
        }
    }
}
