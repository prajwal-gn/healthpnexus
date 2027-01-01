package in.healthpnexus.access;

import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
class AuditTest {
    @Autowired
    MockMvc mvc;

    @Autowired
    ConsentService consents;

    @MockitoBean
    PatientRecords records;

    final String patient = UUID.randomUUID().toString();
    final String record = UUID.randomUUID().toString();

    @BeforeEach
    void linkedPatient() {
        when(records.find(record)).thenReturn(Optional.of(new PatientRecords.Patient(patient, "1990-01-01")));
    }

    @Test
    void consentChangesAndChecksAreListedByPatient() throws Exception {
        consents.grant(patient, "doctor", Purpose.TREATMENT, DataScope.LAB_REPORTS, 1);
        consents.check("stranger", patient, Purpose.TREATMENT, DataScope.EVERYTHING);
        mvc.perform(get("/api/v1/admin/audit").param("patientId", record).with(role("admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].action").value("access.check"))
                .andExpect(jsonPath("$.data.items[0].outcome").value("denied"))
                .andExpect(jsonPath("$.data.items[1].action").value("consent.grant"));
        mvc.perform(get("/api/v1/admin/audit").param("patientId", record).param("limit", "1")
                        .with(role("admin")))
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.nextCursor").isNotEmpty());
    }

    @Test
    void refusedRequestsAreLogged() throws Exception {
        String request = "req_" + UUID.randomUUID().toString().replace("-", "");
        mvc.perform(post("/api/admin/clinics").header("X-Request-Id", request).with(role("patient"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"x\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/audit").with(role("admin")))
                .andExpect(jsonPath("$.items[?(@.requestId == '" + request + "')].action").value("request.denied"));
    }

    @Test
    void onlyAdminCanRead() throws Exception {
        mvc.perform(get("/api/admin/audit").with(role("clinician"))).andExpect(status().isForbidden());
    }

    private static RequestPostProcessor role(String name) {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_" + name));
    }
}
