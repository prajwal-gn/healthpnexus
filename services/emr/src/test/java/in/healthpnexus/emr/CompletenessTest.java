package in.healthpnexus.emr;

import static in.healthpnexus.emr.Completeness.Status.ANSWERED;
import static in.healthpnexus.emr.Completeness.Status.NOT_NEEDED;
import static in.healthpnexus.emr.Completeness.Status.NOT_RECORDED;
import static in.healthpnexus.emr.Completeness.Status.UNKNOWN;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class CompletenessTest {
    @Test
    void blankIntakeIsNotRecorded() {
        assertEquals(List.of(NOT_RECORDED, NOT_RECORDED, NOT_RECORDED), statuses(Map.of()));
    }

    @Test
    void answeredWaistWithoutADateIsAGap() {
        assertEquals(List.of(ANSWERED, NOT_RECORDED, UNKNOWN, NOT_NEEDED),
                statuses(Map.of("waistCm", 92, "waistTapeSiteMissing", "UNKNOWN")));
    }

    @Test
    void blanksAfterAMissingReasonAreNotGaps() {
        assertEquals(List.of(UNKNOWN, NOT_NEEDED, NOT_NEEDED), statuses(Map.of("waistCmMissing", "UNKNOWN")));
    }

    private static List<Completeness.Status> statuses(Map<String, Object> intake) {
        return Completeness.check(intake).stream().map(Completeness.Answer::status).toList();
    }
}
