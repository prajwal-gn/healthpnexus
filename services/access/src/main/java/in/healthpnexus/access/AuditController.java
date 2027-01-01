package in.healthpnexus.access;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Read-only view of the audit log, newest first. */
@RestController
public class AuditController {

    record Entry(String id, OffsetDateTime at, String actorId, String action, String recordId,
                 String patientId, String outcome, String requestId) {
    }

    private final JdbcClient db;
    private final PatientRecords records;

    AuditController(JdbcClient db, PatientRecords records) {
        this.db = db;
        this.records = records;
    }

    @GetMapping("/api/admin/audit")
    Map<String, Object> read(@RequestParam(required = false) String patientId,
                             @RequestParam(defaultValue = "50") int limit,
                             @RequestParam(required = false) Long cursor) {
        if (limit < 1 || limit > 200
                || (patientId != null && !patientId.matches("[A-Za-z0-9-]{1,64}"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        StringBuilder sql = new StringBuilder("SELECT * FROM audit_entry WHERE seq < ?");
        List<Object> params = new ArrayList<>();
        params.add(cursor == null ? Long.MAX_VALUE : cursor);
        if (patientId != null) {
            // Some entries know the patient's record, others only the patient's login.
            String userId = records.find(patientId).map(PatientRecords.Patient::userId).orElse(null);
            sql.append(" AND (patient_id = ? OR patient_user_id = ?)");
            params.add(patientId);
            params.add(userId == null ? "" : userId);
        }
        sql.append(" ORDER BY seq DESC LIMIT ?");
        params.add(limit + 1); // one extra shows whether there is a next page

        List<Entry> entries = db.sql(sql.toString())
                .params(params)
                .query((rs, row) -> new Entry("aud_" + rs.getLong("seq"),
                        rs.getObject("occurred_at", OffsetDateTime.class), rs.getString("actor_id"),
                        rs.getString("action"), rs.getString("record_id"), rs.getString("patient_id"),
                        rs.getBoolean("allowed") ? "allowed" : "denied", rs.getString("request_id")))
                .list();

        boolean more = entries.size() > limit;
        List<Entry> items = more ? entries.subList(0, limit) : entries;
        Map<String, Object> page = new LinkedHashMap<>();
        page.put("items", items);
        page.put("nextCursor", more ? items.get(limit - 1).id().substring(4) : null);
        return page;
    }
}
