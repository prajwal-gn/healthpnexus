package in.healthpnexus.emr;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Says what the original intake recorded for the waist questions. It looks at documentation only:
 * it gives no advice, and it does not read addenda or assessments.
 */
final class Completeness {
    enum Status { ANSWERED, UNKNOWN, DECLINED, UNAVAILABLE, NOT_RECORDED, NOT_NEEDED }

    record Answer(String field, Status status) {
    }

    private Completeness() {
    }

    /** The questions are in order. After a recorded missing reason, a later blank is not a gap. */
    static List<Answer> check(Map<String, Object> intake) {
        List<Answer> answers = new ArrayList<>();
        boolean stopped = false;
        for (String field : List.of("waistCm", "waistTapeSite", "previousWaistCm")) {
            Object reason = intake.get(field + "Missing");
            Status status;
            if (intake.get(field) != null) {
                status = Status.ANSWERED;
            } else if (reason != null) {
                status = Status.valueOf(reason.toString());
                stopped = true;
            } else {
                status = stopped ? Status.NOT_NEEDED : Status.NOT_RECORDED;
            }
            answers.add(new Answer(field, status));
            if (field.equals("waistCm") && status == Status.ANSWERED) {
                answers.add(new Answer("waistMeasuredOn",
                        intake.get("waistMeasuredOn") == null ? Status.NOT_RECORDED : Status.ANSWERED));
            }
        }
        return answers;
    }
}
