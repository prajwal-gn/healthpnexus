package in.healthpnexus.twin;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Summarises what is already recorded. It makes no prediction, diagnosis or advice.
 * Every list it is given must be newest first.
 */
public final class TwinBuilder {
    public record Visit(String date, String reason) {
    }

    /** Values from the newest intake only, with its time, so that old readings do not look current. */
    public record Vitals(String recordedAt, Map<String, Object> values) {
    }

    public record AllergyNote(String recordedAt, String text) {
    }

    /** range is "low", "high", "within" or "no_range", against the range printed on that report. */
    public record Reading(String date, BigDecimal value, BigDecimal low, BigDecimal high, String range) {
    }

    public record Result(String test, String unit, Reading latest, List<Reading> earlier) {
    }

    public record OpenOrder(String id, String test, String orderedAt, boolean signed) {
    }

    public record Twin(String patientId, Visit lastVisit, Vitals vitals, List<AllergyNote> allergyNotes,
                       List<Result> results, List<OpenOrder> openOrders, boolean complete) {
    }

    private static final List<String> VITALS = List.of(
            "temperatureC", "pulse", "systolic", "diastolic", "oxygenSaturation", "weightKg");

    private TwinBuilder() {
    }

    public static Twin build(String patientId, List<Map<?, ?>> visits, List<Map<?, ?>> intakes,
                             List<Map<?, ?>> orders, List<Map<?, ?>> observations, boolean complete) {
        return new Twin(patientId,
                visits.isEmpty() ? null : visit(visits.get(0)),
                intakes.isEmpty() ? null : vitals(intakes.get(0)),
                allergies(intakes),
                results(observations),
                openOrders(orders),
                complete);
    }

    private static Visit visit(Map<?, ?> r) {
        String reason = r.get("reasonCode") instanceof List<?> codes && !codes.isEmpty()
                ? string(at(codes.get(0), "text")) : null;
        return new Visit(string(at(r.get("period"), "start")), reason);
    }

    private static Vitals vitals(Map<?, ?> intake) {
        Map<String, Object> answers = answers(intake);
        Map<String, Object> values = new LinkedHashMap<>();
        for (String name : VITALS) {
            if (answers.containsKey(name)) {
                values.put(name, answers.get(name));
            }
        }
        return new Vitals(string(intake.get("authored")), values);
    }

    /**
     * Every different allergy note ever recorded. A newer intake that leaves allergies empty
     * must not hide an older allergy.
     */
    private static List<AllergyNote> allergies(List<Map<?, ?>> intakes) {
        Map<String, AllergyNote> notes = new LinkedHashMap<>();
        for (Map<?, ?> intake : intakes) {
            String text = string(answers(intake).get("allergies"));
            if (text != null) {
                notes.putIfAbsent(text.strip().toLowerCase(),
                        new AllergyNote(string(intake.get("authored")), text));
            }
        }
        return List.copyOf(notes.values());
    }

    private static Map<String, Object> answers(Map<?, ?> intake) {
        Map<String, Object> answers = new LinkedHashMap<>();
        if (intake.get("item") instanceof List<?> items) {
            for (Object item : items) {
                if (at(item, "answer") instanceof List<?> list && !list.isEmpty()
                        && list.get(0) instanceof Map<?, ?> answer && !answer.isEmpty()) {
                    answers.put(string(at(item, "linkId")), answer.values().iterator().next());
                }
            }
        }
        return answers;
    }

    /** One entry per test and unit. Different units are never mixed. */
    private static List<Result> results(List<Map<?, ?>> observations) {
        Map<List<String>, List<Reading>> readings = new LinkedHashMap<>();
        Map<List<String>, List<String>> names = new LinkedHashMap<>();
        for (Map<?, ?> r : observations) {
            if (!"final".equals(r.get("status")) || !(r.get("valueQuantity") instanceof Map<?, ?> quantity)) {
                continue;
            }
            String test = string(at(r.get("code"), "text"));
            String unit = string(quantity.get("unit"));
            List<String> key = List.of(String.valueOf(test).toLowerCase(), String.valueOf(unit));
            names.putIfAbsent(key, java.util.Arrays.asList(test, unit));
            readings.computeIfAbsent(key, k -> new ArrayList<>()).add(reading(r, quantity));
        }
        return readings.entrySet().stream()
                .map(e -> new Result(names.get(e.getKey()).get(0), names.get(e.getKey()).get(1),
                        e.getValue().get(0), List.copyOf(e.getValue().subList(1, e.getValue().size()))))
                .toList();
    }

    private static Reading reading(Map<?, ?> observation, Map<?, ?> quantity) {
        BigDecimal value = number(quantity.get("value"));
        Object range = observation.get("referenceRange") instanceof List<?> ranges && !ranges.isEmpty()
                ? ranges.get(0) : null;
        BigDecimal low = number(at(at(range, "low"), "value"));
        BigDecimal high = number(at(at(range, "high"), "value"));
        String position = "no_range";
        if (value != null && low != null && high != null) {
            position = value.compareTo(low) < 0 ? "low" : value.compareTo(high) > 0 ? "high" : "within";
        }
        return new Reading(string(observation.get("effectiveDateTime")), value, low, high, position);
    }

    private static List<OpenOrder> openOrders(List<Map<?, ?>> orders) {
        return orders.stream()
                .filter(o -> "active".equals(o.get("status")))
                .map(o -> new OpenOrder(string(o.get("id")), string(at(o.get("code"), "text")),
                        string(o.get("authoredOn")),
                        o.get("extension") instanceof List<?> extensions && extensions.stream()
                                .anyMatch(e -> "urn:healthpnexus:signature".equals(at(e, "url")))))
                .toList();
    }

    private static BigDecimal number(Object value) {
        return value == null ? null : new BigDecimal(value.toString());
    }

    private static Object at(Object map, String key) {
        return map instanceof Map<?, ?> m ? m.get(key) : null;
    }

    private static String string(Object value) {
        return value == null ? null : value.toString();
    }
}
