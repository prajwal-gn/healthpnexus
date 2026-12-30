package in.healthpnexus.graph;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns FHIR resources into nodes and edges. An edge is added only where the record itself
 * states the link; nothing is matched by name or date.
 */
public final class GraphBuilder {
    public record Node(String id, String type, String label, String date, String status) {
    }

    public record Edge(String from, String to, String type) {
    }

    public record Graph(List<Node> nodes, List<Edge> edges, boolean complete) {
    }

    private final Map<String, Node> nodes = new LinkedHashMap<>();
    private final List<Edge> edges = new ArrayList<>();
    private final String root;

    private GraphBuilder(Map<?, ?> patient) {
        root = "Patient/" + patient.get("id");
        String name = patient.get("name") instanceof List<?> names && !names.isEmpty()
                ? string(at(names.get(0), "text")) : null;
        add(new Node(root, "patient", name, string(patient.get("birthDate")), null));
    }

    public static Graph build(Map<?, ?> patient, List<Map<?, ?>> visits, List<Map<?, ?>> intakes,
                              List<Map<?, ?>> impressions, List<Map<?, ?>> orders,
                              List<Map<?, ?>> results, boolean complete) {
        GraphBuilder graph = new GraphBuilder(patient);
        visits.forEach(graph::visit);
        intakes.forEach(graph::intake);
        // Assessments go in before addenda, so that each addendum finds its assessment.
        impressions.stream().filter(i -> !i.containsKey("previous")).forEach(graph::assessment);
        impressions.stream().filter(i -> i.containsKey("previous")).forEach(graph::addendum);
        orders.forEach(graph::order);
        results.forEach(graph::result);
        return new Graph(List.copyOf(graph.nodes.values()), List.copyOf(graph.edges), complete);
    }

    private void visit(Map<?, ?> r) {
        String reason = r.get("reasonCode") instanceof List<?> codes && !codes.isEmpty()
                ? string(at(codes.get(0), "text")) : null;
        link(root, new Node("Encounter/" + r.get("id"), "visit", reason,
                string(at(r.get("period"), "start")), string(r.get("status"))), "has_visit");
    }

    private void intake(Map<?, ?> r) {
        String complaint = null;
        if (r.get("item") instanceof List<?> items) {
            for (Object item : items) {
                if ("complaint".equals(at(item, "linkId")) && at(item, "answer") instanceof List<?> answers
                        && !answers.isEmpty()) {
                    complaint = string(at(answers.get(0), "valueString"));
                }
            }
        }
        link(parent(at(r.get("encounter"), "reference")), new Node("QuestionnaireResponse/" + r.get("id"),
                "intake", complaint, string(r.get("authored")), null), "has_intake");
    }

    private void assessment(Map<?, ?> r) {
        link(parent(at(r.get("encounter"), "reference")), new Node("ClinicalImpression/" + r.get("id"),
                "assessment", shorten(r.get("summary")), string(r.get("date")), null), "has_assessment");
    }

    private void addendum(Map<?, ?> r) {
        link(parent(at(r.get("previous"), "reference")), new Node("ClinicalImpression/" + r.get("id"),
                "addendum", shorten(r.get("summary")), string(r.get("date")), null), "has_addendum");
    }

    private void order(Map<?, ?> r) {
        link(root, new Node("ServiceRequest/" + r.get("id"), "order", string(at(r.get("code"), "text")),
                string(r.get("authoredOn")), string(r.get("status"))), "has_order");
    }

    private void result(Map<?, ?> r) {
        String id = "Observation/" + r.get("id");
        String label = string(at(r.get("code"), "text"));
        if (r.get("valueQuantity") instanceof Map<?, ?> quantity) {
            label += " " + quantity.get("value") + " " + quantity.get("unit");
        }
        link(root, new Node(id, "result", label, string(r.get("effectiveDateTime")),
                string(r.get("status"))), "has_result");
        if (r.get("derivedFrom") instanceof List<?> sources) {
            for (Object source : sources) {
                String reference = string(at(source, "reference"));
                if (reference != null && reference.startsWith("DocumentReference/")) {
                    link(id, new Node(reference, "document", "Source document", null, null), "extracted_from");
                }
            }
        }
    }

    /** The patient, if the record does not name a parent that is in the graph. */
    private String parent(Object reference) {
        return reference instanceof String id && nodes.containsKey(id) ? id : root;
    }

    private void link(String from, Node to, String type) {
        add(to);
        edges.add(new Edge(from, to.id(), type));
    }

    private void add(Node node) {
        nodes.putIfAbsent(node.id(), node);
    }

    private static Object at(Object map, String key) {
        return map instanceof Map<?, ?> m ? m.get(key) : null;
    }

    private static String string(Object value) {
        return value == null ? null : value.toString();
    }

    private static String shorten(Object value) {
        String text = string(value);
        return text == null || text.length() <= 80 ? text : text.substring(0, 80) + "...";
    }
}
